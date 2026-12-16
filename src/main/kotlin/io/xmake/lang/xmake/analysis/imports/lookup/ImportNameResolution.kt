package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer

/** A module binding and the import call that introduced it. */
data class ImportBindingSite(
    val module: ModuleInScope,
    val isReturnCapture: Boolean = false,
    val importCallPointer: SmartPsiElementPointer<PsiElement>? = null
)

/**
 * `primary` is the latest visible binding for the name.
 * `shadowed` keeps older bindings that resolve to the same imported module as `primary`.
 * `conflicts` keeps older bindings for the same name that resolve to different modules.
 */
data class ImportNameResolution(
    val primary: ImportBindingSite,
    val shadowed: List<ImportBindingSite> = emptyList(),
    val conflicts: List<ImportBindingSite> = emptyList()
)

internal fun resolveImportNames(
    bindings: List<ResolvedImportBinding>,
    importedModulesByResolutionKey: Map<String, ModuleInScope>,
): Map<String, ImportNameResolution> {
    val sitesByName = linkedMapOf<String, MutableList<ImportBindingSite>>()
    for (bound in bindings) {
        val module = importedModulesByResolutionKey[bound.exports.resolutionKey] ?: continue
        val bindingName = bound.binding.bindingName ?: continue
        val site = ImportBindingSite(
            module = module,
            isReturnCapture = bound.binding.isReturnCapture,
            importCallPointer = bound.importCallPointer
        )
        sitesByName.getOrPut(bindingName) { mutableListOf() }.add(site)
    }
    // A later binding replaces an earlier one. Report older candidates newest first.
    return sitesByName.mapValuesNotNull { (_, candidates) ->
        val primary = candidates.lastOrNull() ?: return@mapValuesNotNull null
        val (shadowed, conflicts) = candidates.dropLast(1).asReversed()
            .partition { it.module.resolutionKey == primary.module.resolutionKey }
        ImportNameResolution(primary, shadowed, conflicts)
    }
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
