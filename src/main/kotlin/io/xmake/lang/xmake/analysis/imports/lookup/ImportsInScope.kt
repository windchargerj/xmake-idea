package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ReadAction
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.imports.syntax.PsiImport
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.catalog.api.ApiModel

/** Imports visible at one script location. */
class ImportsInScope internal constructor(
    declarations: List<PsiImport>,
    bindingsFor: (List<PsiImport>) -> List<ResolvedImportBinding>,
) {
    private val bindings by lazy { bindingsFor(declarations) }
    private val receivers by lazy { receiverBindingsByName(bindings) }
    private val modulesByKey by lazy { modulesByResolutionKey(bindings) }
    private val inheritedApis by lazy { inheritedApisByName(bindings) }

    val importedModules: List<ModuleInScope>
        get() = read { modulesByKey.values.toList() }

    val inheritedModules: List<ModuleInScope>
        get() = read {
            bindings.asSequence()
                .filter { it.binding.inheritsApis }
                .map { it.exports.resolutionKey }
                .distinct()
                .map { modulesByKey.getValue(it) }
                .toList()
        }

    // Both kinds of name are completion candidates. Only environment names resolve as receivers.
    val importedNames: List<String>
        get() = read {
            buildSet {
                for (module in modulesByKey.values) {
                    addAll(module.namesInScope)
                    addAll(module.captureNames)
                }
            }.toList()
        }

    // Completion needs all qualified candidates in inheritance order, even for a shared short name.
    val inheritedCallableApis: List<ApiModel>
        get() = inheritedModules.flatMap { it.apis }.distinctBy { it.fullName }

    fun resolveInheritedApi(name: String): ApiModel? = read { inheritedApis[name] }

    // The winning import owns the declaration. Several aliases can share the same exports.
    internal fun resolveReceiver(name: String): VisibleSymbol.ImportedModule? = read {
        val receiver = receivers[name] ?: return@read null
        VisibleSymbol.ImportedModule(name, receiver.exports, receiver.importCallPointer)
    }

    fun resolveReceiverModule(name: String): ModuleInScope? = read {
        receivers[name]?.let { modulesByKey.getValue(it.exports.resolutionKey) }
    }

    // Two locals can share a name. Match the initializing call to distinguish their captures.
    fun resolveReturnCaptureModule(importCall: PsiElement): ModuleInScope? = read {
        bindings.firstOrNull { it.captures(importCall) }?.let { modulesByKey.getValue(it.exports.resolutionKey) }
    }

    private fun ResolvedImportBinding.captures(call: PsiElement): Boolean {
        if (binding.captureName == null) return false
        val element = importCallPointer?.element ?: return false
        return element === call || (element.containingFile === call.containingFile && element.textRange == call.textRange)
    }

    private inline fun <T> read(crossinline action: () -> T): T =
        ReadAction.computeBlocking<T, RuntimeException> { action() }
}
