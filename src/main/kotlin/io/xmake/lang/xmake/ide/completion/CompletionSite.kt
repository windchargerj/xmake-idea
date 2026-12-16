package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.language.XMakeFile

/** Shared only by detection and candidate collection in one synchronous completion request. */
internal class CompletionSite(val parameters: CompletionParameters) {
    // The completion copy contains IDEA's dummy identifier. Prefer real PSI for semantic queries.
    val copyPosition get() = parameters.position
    val place = parameters.originalPosition ?: copyPosition

    val originalFile: XMakeFile? by lazy(LazyThreadSafetyMode.NONE) {
        completionFileOf(place.project, parameters.originalFile)
    }

    val lookupView: ApiLookupView by lazy(LazyThreadSafetyMode.NONE) {
        originalFile?.let { LookupContext.at(it, parameters.offset) } ?: LookupContext.at(place)
    }
}
