package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.language.XMakeFile

internal object CompletionLookupContextResolver {

    fun inferLookupView(parameters: CompletionParameters): ApiLookupView {
        val position = parameters.originalPosition ?: parameters.position
        val file = completionFileOf(position.project, parameters.originalFile)
            ?: return LookupContext.at(position)
        return inferLookupView(file, parameters.offset)
    }

    fun inferLookupView(file: XMakeFile, caretOffset: Int): ApiLookupView =
        LookupContext.at(file, caretOffset)
}
