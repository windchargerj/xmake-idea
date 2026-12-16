package io.xmake.lang.xmake.ide.annotation

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
import io.xmake.lang.xmake.ide.annotation.diagnostics.DiagnosticAnnotationStage
import io.xmake.lang.xmake.ide.annotation.highlighting.XMakeSemanticHighlightAnnotationStage
import io.xmake.lang.xmake.ide.annotation.policy.XMakePolicyAnnotationStage

class XMakeAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        if (element is LuaString) {
            XMakePolicyAnnotationStage.annotate(element, holder)
            return
        }

        if (element !is LuaIdentifier) return

        val view = IdentifierSemanticQuery.view(element) ?: return
        DiagnosticAnnotationStage.annotate(element, view.diagnostics, holder)
        view.classification?.let { classification ->
            XMakeSemanticHighlightAnnotationStage.annotate(element, classification, holder)
        }
    }
}
