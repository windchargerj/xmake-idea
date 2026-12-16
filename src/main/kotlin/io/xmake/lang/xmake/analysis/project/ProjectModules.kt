package io.xmake.lang.xmake.analysis.project

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

internal data class ModuleMembers(
    val functions: List<ApiModel>,
    val children: List<String>,
)

internal interface ProjectModules {
    fun resolveReceiver(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?,
    ): MemberReceiver.Module?

    fun resolvePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null,
    ): String? = resolveReceiver(modulePath, context, file, place)?.path?.value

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

    /** Reuse the inferred receiver, including the exports selected by a local binding. */
    fun completionMembers(receiver: MemberReceiver.Module, context: ApiLookupView): ModuleMembers

    /** Only unbound names need a scope lookup at the completion site. */
    fun completionMembers(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null,
    ): ModuleMembers {
        val receiver = resolveReceiver(modulePath, context, file, place) ?: return ModuleMembers(emptyList(), emptyList())
        return completionMembers(receiver, context)
    }

    fun importChildren(prefix: String, position: PsiElement? = null): List<String>
}
