package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.DomainEvidenceSource

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile

/** The names of the two calls that open and close one scope. */
internal data class ScopePair(val opening: TextRange, val closing: TextRange)

/** Which opening call a closing call belongs to, as the model of the scopes knows it. The lexer
 *  cannot tell: `target` and `target_end` are ordinary names in it, and a callback's parameter
 *  may be called `target` too. */
internal object ScopePairs {

    /** The pair of the scope whose opening or closing call has its name where the caret is, on
     *  the name or just behind it; null anywhere else, and for a scope that is still open. */
    fun at(file: PsiFile, offset: Int): ScopePair? =
        file.xmakeScopes().regions.asSequence()
            .filter { it.evidenceSource == DomainEvidenceSource.PARSED }
            .mapNotNull { region ->
                val opening = DomainRegionCalls.opening(file, region)?.calledFunction ?: return@mapNotNull null
                val closing = DomainRegionCalls.closing(file, region)?.calledFunction ?: return@mapNotNull null
                ScopePair(opening.textRange, closing.textRange)
            }
            .firstOrNull { pair -> pair.touches(offset) }

    private fun ScopePair.touches(offset: Int): Boolean =
        opening.containsOffset(offset) || closing.containsOffset(offset) ||
            offset == opening.endOffset || offset == closing.endOffset
}
