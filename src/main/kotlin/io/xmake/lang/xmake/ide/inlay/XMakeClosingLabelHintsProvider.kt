package io.xmake.lang.xmake.ide.inlay

import com.intellij.codeInsight.hints.declarative.HintColorKind
import com.intellij.codeInsight.hints.declarative.HintFontSize
import com.intellij.codeInsight.hints.declarative.HintFormat
import com.intellij.codeInsight.hints.declarative.InlayHintsCollector
import com.intellij.codeInsight.hints.declarative.InlayHintsProvider
import com.intellij.codeInsight.hints.declarative.InlayTreeSink
import com.intellij.codeInsight.hints.declarative.InlineInlayPosition
import com.intellij.codeInsight.hints.declarative.OwnBypassCollector
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.context.ScopeClosingLabels
import io.xmake.lang.xmake.language.XMakeFile

/** The name of a scope behind the call that closes it, `target_end() core`, the way Kotlin
 *  names the end of a long block. A scope that opens and closes on one line gets no label: its
 *  opening call is still in sight. */
class XMakeClosingLabelHintsProvider : InlayHintsProvider {

    override fun createCollector(file: PsiFile, editor: Editor): InlayHintsCollector? =
        (file as? XMakeFile)?.let { ClosingLabelCollector(editor.document) }

    private class ClosingLabelCollector(private val document: Document) : OwnBypassCollector {

        override fun collectHintsForFile(file: PsiFile, sink: InlayTreeSink) {
            for (label in ScopeClosingLabels.inFile(file)) {
                if (document.getLineNumber(label.opensAt) == document.getLineNumber(label.closesAt)) {
                    continue
                }
                sink.addPresentation(
                    InlineInlayPosition(label.closesAt, relatedToPrevious = true),
                    null,
                    null,
                    HintFormat.default
                        .withColorKind(HintColorKind.TextWithoutBackground)
                        .withFontSize(HintFontSize.ABitSmallerThanInEditor),
                ) {
                    text(" ${label.name}")
                }
            }
        }
    }
}
