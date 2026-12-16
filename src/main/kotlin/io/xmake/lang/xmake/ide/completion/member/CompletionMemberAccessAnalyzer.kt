package io.xmake.lang.xmake.ide.completion.member

import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.language.XMakeFile

internal object CompletionMemberAccessAnalyzer {

    fun detectContext(
        position: PsiElement,
        editor: Editor? = null,
        originalFile: XMakeFile? = null,
        apiContext: ApiLookupView
    ): CompletionContext.MemberAccess? {
        val candidate = CompletionMemberAccessCandidateDetector.detect(position, editor) ?: return null
        val resolution = CompletionReceiverResolver.resolve(candidate, position, originalFile, apiContext)
        return when (resolution) {
            is CompletionMemberAccessResolution.Matched -> resolution.result
            CompletionMemberAccessResolution.Incompatible -> null
            CompletionMemberAccessResolution.Unresolved -> {
                // Only an unbound dotted access can name a module directly.
                val path = candidate.receiverPath
                if (candidate.memberAccess != MemberAccess.DOT || path.isEmpty()) return null
                if (!isValidModule(path, position, originalFile, apiContext)) return null
                CompletionMemberAccessResultFactory.moduleMemberAccessResult(path)
            }
        }
    }

    fun isValidModule(
        moduleName: String,
        position: PsiElement,
        originalFile: XMakeFile? = null,
        apiContext: ApiLookupView
    ): Boolean {
        val api = position.project.xmakeApi
        val file = originalFile ?: completionFileOf(position.project, position.containingFile)
        return api.isVisibleModulePath(moduleName, apiContext, file, position)
    }
}
