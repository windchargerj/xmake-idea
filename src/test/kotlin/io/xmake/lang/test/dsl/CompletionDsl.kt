package io.xmake.lang.test.dsl

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.CompletionSorter
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.completion.PrefixMatcher
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.openapi.editor.Editor
import com.intellij.patterns.ElementPattern
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.ide.completion.XMakeCompletionContributor
import java.lang.reflect.Proxy

/** What the plugin's completion contributor answers at the caret: the values it offers, and
 *  whether it stopped the result, which the lookup does not show. */
class CompletionAnswer internal constructor(
    val values: List<String>,
    val stopped: Boolean,
)

/** Runs the plugin's completion contributor alone, on the parameters the platform hands it. */
internal fun ConfiguredCodeView.completionAnswer(): CompletionAnswer {
    val recording = RecordingResultSet()
    val parameters = completionParametersAt(position, file, caretOffset, editor)
    XMakeCompletionContributor().fillCompletionVariants(parameters, recording)
    return CompletionAnswer(recording.values, recording.isStopped)
}

/** The parameters the platform hands a completion contributor at the caret. */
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
    val completionProcess = Proxy.newProxyInstance(
        completionProcessClass.classLoader,
        arrayOf(completionProcessClass)
    ) { _, method, _ ->
        when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            else -> null
        }
    }
    return constructor.newInstance(
        position,
        file,
        CompletionType.BASIC,
        offset,
        1,
        editor,
        completionProcess,
        false,
        false
    )
        as CompletionParameters
}

/** A result set that keeps what the contributor adds and answers [CompletionResultSet.isStopped]
 *  the way the platform's own result set does. */
private class RecordingResultSet : CompletionResultSet(PrefixMatcher.ALWAYS_TRUE, { }, null) {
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
