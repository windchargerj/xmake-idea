package io.xmake.lang.xmake.ide.completion.member

import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.context.ApiLookupView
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
        return resolveCandidate(candidate, position, originalFile, apiContext)
    }

    fun isValidModule(
        moduleName: String,
        position: PsiElement,
        originalFile: XMakeFile? = null,
        apiContext: ApiLookupView
    ): Boolean {
        val api = position.project.xmakeApi
        val file = originalFile ?: completionFileOf(position.project, position.containingFile)
        // Member access should only accept modules that are visible from the current
        // domain, such as builtins or imported aliases. Canonical extension-module
        // paths like `core.base` are handled later once semantic analysis resolves an
        // alias/import to that canonical path.
        return api.isVisibleModulePath(moduleName, apiContext, file, position)
    }

    private fun resolveCandidate(
        candidate: CompletionMemberAccessCandidate,
        position: PsiElement,
        originalFile: XMakeFile?,
        apiContext: ApiLookupView
    ): CompletionContext.MemberAccess? {
        return when (
            val aliasResolution = CompletionReceiverResolver.resolve(
                candidate = candidate,
                position = position,
                originalFile = originalFile,
                apiContext = apiContext
            )
        ) {
            is CompletionMemberAccessResolution.Matched -> aliasResolution.result
            CompletionMemberAccessResolution.Incompatible -> null
            CompletionMemberAccessResolution.Unresolved -> when (candidate.memberAccess) {
                MemberAccess.DOT ->
                    candidate.receiverPath
                        .takeIf { it.isNotEmpty() && isValidModule(it, position, originalFile, apiContext) }
                        ?.let(CompletionMemberAccessResultFactory::moduleMemberAccessResult)

                MemberAccess.COLON, MemberAccess.UNKNOWN -> null
            }
        }
    }
}
