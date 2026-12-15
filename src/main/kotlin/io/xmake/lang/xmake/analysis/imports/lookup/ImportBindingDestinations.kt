package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer

/** The import bindings a name resolves through: the destination a lookup hands out, and
 *  the ordered candidates for the name. */

/**
 * One import binding a name resolves through: the imported module it points to, whether it is a
 * return capture, and the import call that made it. Not an xmake build target.
 */
data class ImportBindingDestination(
    val module: ResolvedImportModuleView,
    val isReturnCapture: Boolean = false,
    val declarationPointer: SmartPsiElementPointer<PsiElement>? = null
)

/**
 * Ordered binding candidates for a visible import name.
 * These destinations are imported modules pointed to by import bindings, not xmake build targets.
 *
 * `primary` is the latest visible binding for the name.
 * `shadowed` keeps older bindings that resolve to the same imported module as `primary`.
 * `conflicts` keeps older bindings for the same name that resolve to different modules.
 */
data class ImportBindingDestinations(
    val primary: ImportBindingDestination,
    val shadowed: List<ImportBindingDestination> = emptyList(),
    val conflicts: List<ImportBindingDestination> = emptyList()
)
