package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.ide.completion.member.MemberAccessSyntaxDetector
import io.xmake.lang.xmake.language.XMakeFile

/** Shared only by detection and candidate collection in one synchronous completion request. */
internal class CompletionSite(val parameters: CompletionParameters) {
    // At EOF IDEA may only have a position in the copy with its dummy identifier.
    val originalPositionOrCopy = parameters.originalPosition ?: parameters.position

    // A just-typed separator may be missing from the PSI. Use the same range for lookup and prefix matching.
    val typedMemberAccess by lazy(LazyThreadSafetyMode.NONE) {
        MemberAccessSyntaxDetector.fromDocument(parameters.editor)
    }

    val originalXMakeFile: XMakeFile? by lazy(LazyThreadSafetyMode.NONE) {
        completionFileOf(parameters.originalFile.project, parameters.originalFile)
    }

    val semanticView: ApiLookupView by lazy(LazyThreadSafetyMode.NONE) {
        val file = originalXMakeFile
        if (file != null) LookupContext.at(file, parameters.offset)
        else LookupContext.at(originalPositionOrCopy)
    }

    // Only suggestions may use the definition scope when callers are unknown.
    val completionView: ApiLookupView by lazy(LazyThreadSafetyMode.NONE) { semanticView.forCompletion() }
}
