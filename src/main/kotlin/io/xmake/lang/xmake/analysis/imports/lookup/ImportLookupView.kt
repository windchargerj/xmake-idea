package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.modules.ResolvedImportedModuleExports
import io.xmake.lang.xmake.analysis.script.imports.PsiImport
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Immutable lookup view of imports available from a xmake Lua script location.
 * Produced by file-level import lookup queries.
 *
 * This is the central import lookup view used for import-aware resolution. A name resolves to
 * its binding destinations, the latest binding first; the receiver index leaves return captures
 * (`local json = import(...)`) to the unqualified one.
 */
class ImportLookupView internal constructor(
    private val project: Project,
    declarations: List<PsiImport>,
    bindingsFor: (List<PsiImport>) -> List<ResolvedImportBinding>,
) {
    private val bindings: List<ResolvedImportBinding> by lazy { bindingsFor(declarations) }

    private val receiverBindings: List<ResolvedImportBinding> by lazy {
        bindings.filter { !it.binding.isReturnCapture }
    }

    private val importedModulesByResolutionKey: Map<String, ResolvedImportModuleView> by lazy {
        mergeImportedModules(bindings)
    }

    private val receiverModulesByResolutionKey: Map<String, ResolvedImportModuleView> by lazy {
        mergeImportedModules(receiverBindings)
    }

    private val unqualifiedBindingDestinationsByName: Map<String, ImportBindingDestinations> by lazy {
        bindingDestinationsByName(
            bindings = bindings,
            importedModulesByResolutionKey = importedModulesByResolutionKey
        )
    }

    private val receiverBindingDestinationsByName: Map<String, ImportBindingDestinations> by lazy {
        bindingDestinationsByName(
            bindings = receiverBindings,
            importedModulesByResolutionKey = receiverModulesByResolutionKey
        )
    }

    private val inheritedApiExposuresByName: Map<String, InheritedApiExposures> by lazy {
        inheritedApiExposuresByName(receiverBindings)
    }

    val importedModules: List<ResolvedImportModuleView>
        get() = read { importedModulesByResolutionKey.values.toList() }

    val inheritedModules: List<ResolvedImportModuleView>
        get() = read {
            receiverBindings.asSequence()
                .filter { it.binding.inheritsApis }
                .mapNotNull { bound -> receiverModulesByResolutionKey[bound.exports.resolutionKey] }
                .distinctBy { it.resolutionKey }
                .toList()
        }

    fun resolveReceiverModule(name: String): ResolvedImportModuleView? =
        read { receiverBindingDestinationsByName[name]?.primary?.module }

    fun resolveUnqualifiedBindingDestinations(name: String): ImportBindingDestinations? =
        read { unqualifiedBindingDestinationsByName[name] }

    fun resolveReceiverBindingDestinations(name: String): ImportBindingDestinations? =
        read { receiverBindingDestinationsByName[name] }

    @RequiresReadLock
    fun getDeclarationElement(destination: ImportBindingDestination): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (project.isDisposed) return null
        return destination.declarationPointer?.element?.takeIf { element ->
            element.project === project && element.isValid
        }
    }

    fun resolveInheritedApiExposures(name: String): InheritedApiExposures? =
        read { inheritedApiExposuresByName[name] }

    private inline fun <T> read(crossinline action: () -> T): T =
        ReadAction.computeBlocking<T, RuntimeException> { action() }
}

internal fun mergeImportedModules(bindings: List<ResolvedImportBinding>): Map<String, ResolvedImportModuleView> =
    bindings
        .groupBy { it.exports.resolutionKey }
        .mapValues { (_, entries) ->
            entries.first().exports.toResolvedImportModuleView(entries.map { it.binding })
        }

private fun ResolvedImportedModuleExports.toResolvedImportModuleView(bindings: List<ImportBinding>): ResolvedImportModuleView {
    return ResolvedImportModuleView(
        modulePath = ModulePath(identifier),
        apis = apis,
        declarations = declarations,
        kind = kind,
        receiverBindingNames = bindings.mapNotNull { it.bindingName }.toSet(),
        hasReturnCaptureBinding = bindings.any { it.isReturnCapture },
        resolutionKey = resolutionKey
    )
}

internal fun bindingDestinationsByName(
    bindings: List<ResolvedImportBinding>,
    importedModulesByResolutionKey: Map<String, ResolvedImportModuleView>,
): Map<String, ImportBindingDestinations> {
    val destinationsByName = linkedMapOf<String, MutableList<ImportBindingDestination>>()
    bindings.forEach { bound ->
        val module = importedModulesByResolutionKey[bound.exports.resolutionKey] ?: return@forEach
        val bindingName = bound.binding.bindingName ?: return@forEach
        val destination = ImportBindingDestination(
            module = module,
            isReturnCapture = bound.binding.isReturnCapture,
            declarationPointer = bound.declarationPointer
        )
        destinationsByName.getOrPut(bindingName) { mutableListOf() }.add(destination)
    }
    return destinationsByName.mapValuesNotNull { (_, candidates) ->
        toImportBindingDestinations(candidates)
    }
}

private fun toImportBindingDestinations(candidates: List<ImportBindingDestination>): ImportBindingDestinations? {
    if (candidates.isEmpty()) return null
    val primary = candidates.last()
    val (shadowed, conflicts) = candidates.dropLast(1)
        .asReversed()
        .partition { it.module.resolutionKey == primary.module.resolutionKey }
    return ImportBindingDestinations(
        primary = primary,
        shadowed = shadowed,
        conflicts = conflicts
    )
}

internal fun inheritedApiExposuresByName(
    bindings: List<ResolvedImportBinding>
): Map<String, InheritedApiExposures> {
    val exposuresByName = linkedMapOf<String, MutableList<ApiModel>>()
    bindings
        .filter { it.binding.inheritsApis }
        .forEach { bound ->
            bound.exports.apis.forEach { exportedApi ->
                exposuresByName.getOrPut(exportedApi.name) { mutableListOf() }.add(exportedApi)
            }
        }
    return exposuresByName.mapValuesNotNull { (_, candidates) ->
        toInheritedApiExposures(candidates)
    }
}

private fun toInheritedApiExposures(candidates: List<ApiModel>): InheritedApiExposures? {
    if (candidates.isEmpty()) return null
    val primary = candidates.first()
    val (shadowed, conflicts) = candidates.drop(1)
        .partition { it.fullName == primary.fullName }
    return InheritedApiExposures(
        primary = primary,
        shadowed = shadowed,
        conflicts = conflicts
    )
}

internal inline fun <K, V, R : Any> Map<K, V>.mapValuesNotNull(
    transform: (Map.Entry<K, V>) -> R?
): Map<K, R> {
    val result = linkedMapOf<K, R>()
    for (entry in entries) {
        transform(entry)?.let { value ->
            result[entry.key] = value
        }
    }
    return result
}
