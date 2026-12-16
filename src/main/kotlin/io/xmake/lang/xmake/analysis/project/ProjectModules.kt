package io.xmake.lang.xmake.analysis.project

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

internal data class ModuleMembers(
    val functions: List<ApiModel>,
    val children: List<String>,
)

internal interface ProjectModules {
    fun resolvePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null,
    ): String?

    fun isVisible(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null,
    ): Boolean

    /** Includes intermediate paths that only expose child modules. */
    fun isVisiblePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null,
    ): Boolean

    /** Functions reachable by the name as written in the file. */
    fun visibleFunctions(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null,
    ): List<ApiModel>

    /** A bound receiver uses its own exports. Only unbound names need a scope lookup. */
    fun completionMembers(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null,
        binding: ImportedModuleBinding? = null,
    ): ModuleMembers

    fun importChildren(prefix: String, position: PsiElement? = null): List<String>
}
