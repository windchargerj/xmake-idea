package io.xmake.lang.xmake.analysis.project

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel

internal data class ModuleMembers(
    val functions: List<ApiModel>,
    val children: List<String>,
)

internal interface ProjectModules {
    /** Reuse the inferred receiver, including the exports selected by a local binding. */
    fun completionMembers(receiver: MemberReceiver.Module, context: ApiLookupView): ModuleMembers

    fun importChildren(prefix: String, position: PsiElement? = null): List<String>
}
