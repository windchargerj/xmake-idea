package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.DomainEvidenceSource

import com.intellij.psi.PsiFile

/** The name of a scope, to show behind the call that closes it. */
internal data class ScopeClosingLabel(
    /** Where the opening call starts: a label on the same line says nothing the eye cannot see. */
    val opensAt: Int,
    /** Just behind the closing statement, behind its `;` too when it has one. */
    val closesAt: Int,
    val name: String,
)

internal object ScopeClosingLabels {

    /** One label for every scope a closing call ends and a plain string names. A scope still
     *  open, one a name computed at run time gives (`namespace(ns)`), and one the parser only
     *  recovered have none. */
    fun inFile(file: PsiFile): List<ScopeClosingLabel> =
        file.xmakeScopes().regions.mapNotNull { region ->
            if (region.evidenceSource != DomainEvidenceSource.PARSED) return@mapNotNull null
            val opening = DomainRegionCalls.opening(file, region) ?: return@mapNotNull null
            val closing = DomainRegionCalls.closing(file, region) ?: return@mapNotNull null
            val name = DomainRegionCalls.declaredName(opening) ?: return@mapNotNull null
            val statementEnd = maxOf(closing.textRange.endOffset, region.rangeEndOffset ?: 0)
            ScopeClosingLabel(
                opensAt = opening.textRange.startOffset,
                closesAt = if (file.text.startsWith(";", statementEnd)) statementEnd + 1 else statementEnd,
                name = name,
            )
        }
}
