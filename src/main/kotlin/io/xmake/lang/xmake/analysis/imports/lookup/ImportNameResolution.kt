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
    for ((binding, exports, importCallPointer) in bindings) {
        val module = importedModulesByResolutionKey[exports.resolutionKey] ?: continue
        val name = binding.bindingName ?: continue
        val site = ImportBindingSite(
            module = module,
            isReturnCapture = binding.isReturnCapture,
            importCallPointer = importCallPointer
        )
        sitesByName.getOrPut(name) { mutableListOf() }.add(site)
    }

    // A later import rebinds the name (including _super). Keep the names in first-seen order.
    return sitesByName.mapValuesNotNull { (_, sites) ->
        val newestFirst = sites.asReversed()
        val primary = newestFirst.firstOrNull() ?: return@mapValuesNotNull null
        val (shadowed, conflicts) = newestFirst.drop(1).partition {
            it.module.resolutionKey == primary.module.resolutionKey
        }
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
