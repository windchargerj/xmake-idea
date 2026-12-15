package io.xmake.lang.xmake.ide.annotation.diagnostics

import com.intellij.lang.annotation.AnnotationHolder
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnostic

object DiagnosticAnnotationStage {

    fun annotate(
        element: LuaIdentifier,
        diagnostics: List<XMakeDiagnostic>,
        holder: AnnotationHolder
    ) {
        diagnostics.forEach { diagnostic ->
            val range = DiagnosticAnnotationPresentation.range(diagnostic, element) ?: return@forEach
            val severity = DiagnosticAnnotationPresentation.severity(diagnostic)
            holder.newAnnotation(severity, diagnostic.message)
                .range(range)
                .highlightType(DiagnosticAnnotationPresentation.highlightType(diagnostic))
                .problemGroup(XMakeSemanticProblemGroup)
                .create()
        }
    }
}
