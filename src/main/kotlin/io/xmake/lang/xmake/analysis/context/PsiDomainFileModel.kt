package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.util.TextRange
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.language.source.TextSpan

internal data class PsiDomainFileModel(
    val fileScope: FileScope,
    val scriptContextRegions: List<PsiScriptContextRegion> = emptyList()
) {
    val regions: List<DomainRegion>
        get() = fileScope.regions

    fun enclosingRegion(offset: Int, predicate: (DomainRegion) -> Boolean): DomainRegion? =
        fileScope.enclosingRegion(offset, predicate)

    fun scriptSearchRootRangeAt(offset: Int): TextRange? =
        fileScope.scriptSearchRootRangeAt(offset)?.toTextRange()

    fun stateAt(offset: Int): DomainState =
        fileScope.stateAt(offset)

    fun enclosingConfigurationRegion(offset: Int): DomainRegion? =
        enclosingRegion(offset) { it.domain == DomainKind.CONFIGURATION }

    private fun TextSpan.toTextRange(): TextRange =
        TextRange(startOffset, endOffset)
}
