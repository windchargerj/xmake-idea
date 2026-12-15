package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.language.XMakeFile

/** Reads the scope of a completion the way every other feature reads the scope of a position. */
internal object CompletionLookupContextResolver {

    fun inferLookupView(parameters: CompletionParameters): ApiLookupView {
        val file = completionFileOf(
            (parameters.originalPosition ?: parameters.position).project,
            parameters.originalFile
        )
        return if (file != null) {
            inferLookupView(file, parameters.offset)
        } else {
            ApiLookupView.fromState(PsiDomainContextQuery.stateAt(parameters.originalPosition ?: parameters.position))
        }
    }

    /** The scope at [caretOffset] in the file the user is editing. */
    fun inferLookupView(file: XMakeFile, caretOffset: Int): ApiLookupView =
        ApiLookupView.fromState(PsiDomainContextQuery.stateAt(file, caretOffset))
}
