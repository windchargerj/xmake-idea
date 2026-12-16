package io.xmake.lang.test.dsl

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.CompletionSorter
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.completion.PlainPrefixMatcher
import com.intellij.codeInsight.completion.PrefixMatcher
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.patterns.ElementPattern
import io.xmake.lang.xmake.ide.completion.XMakeCompletionContributor

/** The plugin's submissions before prefix filtering and its stopHere decision.
 *  Use [ConfiguredCodeView.completeBasic] to check what the editor actually offers. */
internal class CompletionAnswer(
    val unfilteredValues: List<String>,
    val stopped: Boolean,
)

/** Runs only the plugin, with synthetic parameters and no IntelliJ lookup. */
internal fun ConfiguredCodeView.completionAnswer(): CompletionAnswer {
    val recording = RecordingResultSet()
    XMakeCompletionContributor().fillCompletionVariants(completionParameters(), recording)
    return CompletionAnswer(recording.values, recording.isStopped)
}

/** Only context and contributor tests need the original PSI before lookup filtering.
 * Keep the platform's internal constructor here. The process models explicit invocation. */
@Suppress("InternalApiUsage")
internal fun ConfiguredCodeView.completionParameters(): CompletionParameters =
    CompletionParameters(position, file, CompletionType.BASIC, caretOffset, 1, editor) { false }

/** All matcher views deliberately share one stop flag and record every submission. */
private class RecordingResultSet : CompletionResultSet(PlainPrefixMatcher(""), { }, null) {
    val values = mutableListOf<String>()

    override fun addElement(element: LookupElement) {
        values += element.lookupString
    }

    override fun withPrefixMatcher(matcher: PrefixMatcher): CompletionResultSet = this

    override fun withPrefixMatcher(prefix: String): CompletionResultSet = this

    override fun withRelevanceSorter(sorter: CompletionSorter): CompletionResultSet = this

    override fun addLookupAdvertisement(text: String) {}

    override fun caseInsensitive(): CompletionResultSet = this

    override fun restartCompletionOnPrefixChange(elementPattern: ElementPattern<String>) {}

    override fun restartCompletionWhenNothingMatches() {}
}
