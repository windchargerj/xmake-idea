package io.xmake.lang.xmake.ide.annotation.highlighting

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.ide.highlighting.IdentifierHighlightTextAttributes

internal object XMakeSemanticHighlightAnnotationStage {
    fun annotate(
        element: LuaIdentifier,
        classification: IdentifierClassificationKind,
        holder: AnnotationHolder
    ) {
        holder.highlight(element, IdentifierHighlightTextAttributes.get(classification))
    }

    private fun AnnotationHolder.highlight(element: LuaIdentifier, textAttributes: TextAttributesKey) {
        newSilentAnnotation(HighlightSeverity.TEXT_ATTRIBUTES)
            .range(element as PsiElement)
            .textAttributes(textAttributes)
            .create()
    }
}
