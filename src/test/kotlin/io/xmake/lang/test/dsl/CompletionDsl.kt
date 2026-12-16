package io.xmake.lang.test.dsl

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.CompletionSorter
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.completion.PlainPrefixMatcher
import com.intellij.codeInsight.completion.PrefixMatcher
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.openapi.editor.Editor
import com.intellij.patterns.ElementPattern
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.ide.completion.XMakeCompletionContributor
import java.lang.reflect.Proxy

/** The plugin's submissions before prefix filtering and its stopHere decision.
 *  Use [ConfiguredCodeView.completeBasic] to check what the editor actually offers. */
class CompletionAnswer internal constructor(
    val unfilteredValues: List<String>,
    val stopped: Boolean,
) {
    @Deprecated("Raw contributor submissions, use completeBasic() for the editor lookup", ReplaceWith("unfilteredValues"))
    val values: List<String> get() = unfilteredValues
}

/** Runs only the plugin, with synthetic parameters and no IntelliJ lookup. */
internal fun ConfiguredCodeView.completionAnswer(): CompletionAnswer {
    val recording = RecordingResultSet()
    val parameters = completionParametersAt(position, file, caretOffset, editor)
    XMakeCompletionContributor().fillCompletionVariants(parameters, recording)
    return CompletionAnswer(recording.values, recording.isStopped)
}

/** Synthetic parameters over the original PSI, without a completion copy or dummy identifier. */
internal fun completionParametersAt(
    position: PsiElement,
    file: PsiFile,
    offset: Int,
    editor: Editor,
): CompletionParameters {
    val completionProcessClass = Class.forName("com.intellij.codeInsight.completion.CompletionProcess")
    val constructor = CompletionParameters::class.java.getDeclaredConstructor(
        PsiElement::class.java,
        PsiFile::class.java,
        CompletionType::class.java,
        Integer.TYPE,
        Integer.TYPE,
        Editor::class.java,
        completionProcessClass,
        java.lang.Boolean.TYPE,
        java.lang.Boolean.TYPE
    )
    constructor.isAccessible = true
    return constructor.newInstance(
        position,
        file,
        CompletionType.BASIC,
        offset,
        1,
        editor,
        emptyCompletionProcess(completionProcessClass),
        false,
        false
    )
}

private fun emptyCompletionProcess(completionProcessClass: Class<*>): Any =
    Proxy.newProxyInstance(
        completionProcessClass.classLoader,
        arrayOf(completionProcessClass)
    ) { _, method, _ ->
        when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            else -> null
        }
    }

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
