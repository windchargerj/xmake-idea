package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.script.imports.PsiImport

/** Imports visible at one script location. Only unqualified lookup includes return captures. */
class ImportsInScope internal constructor(
    private val project: Project,
    declarations: List<PsiImport>,
    bindingsFor: (List<PsiImport>) -> List<ResolvedImportBinding>,
) {
    private val unqualified by lazy { BindingIndex(bindingsFor(declarations)) }
    private val receivers by lazy { BindingIndex(unqualified.bindings.filterNot { it.binding.isReturnCapture }) }
    private val inheritedApis by lazy { inheritedApiExposuresByName(receivers.bindings) }

    private class BindingIndex(val bindings: List<ResolvedImportBinding>) {
        val modulesByKey by lazy { modulesByResolutionKey(bindings) }
        val byName by lazy { resolveImportNames(bindings, modulesByKey) }
    }

    val importedModules: List<ModuleInScope>
        get() = read { unqualified.modulesByKey.values.toList() }

    val inheritedModules: List<ModuleInScope>
        get() = read {
            receivers.bindings.asSequence()
                .filter { it.binding.inheritsApis }
                .mapNotNull { bound -> receivers.modulesByKey[bound.exports.resolutionKey] }
                .distinctBy { it.resolutionKey }
                .toList()
        }

    fun resolveReceiverModule(name: String): ModuleInScope? =
        read { receivers.byName[name]?.primary?.module }

    fun resolveUnqualifiedName(name: String): ImportNameResolution? =
        read { unqualified.byName[name] }

    fun resolveReceiverName(name: String): ImportNameResolution? =
        read { receivers.byName[name] }

    // Two locals can share a name. Match the initializing call to distinguish their captures.
    fun resolveReturnCaptureModule(importCall: PsiElement): ModuleInScope? = read {
        unqualified.bindings.firstNotNullOfOrNull { bound ->
            if (!bound.captures(importCall)) return@firstNotNullOfOrNull null
            unqualified.modulesByKey[bound.exports.resolutionKey]
        }
    }

    private fun ResolvedImportBinding.captures(call: PsiElement): Boolean {
        if (!binding.isReturnCapture) return false
        val element = importCallPointer?.element ?: return false
        return element === call || (element.containingFile === call.containingFile && element.textRange == call.textRange)
    }

    @RequiresReadLock
    fun importCallOf(site: ImportBindingSite): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (project.isDisposed) return null
        return site.importCallPointer?.element?.takeIf { element ->
            element.project === project && element.isValid
        }
    }

    fun resolveInheritedApiExposures(name: String): InheritedApiExposures? =
        read { inheritedApis[name] }

    private inline fun <T> read(crossinline action: () -> T): T =
        ReadAction.computeBlocking<T, RuntimeException> { action() }
}
