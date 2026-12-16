package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.context.PsiScopeSnapshot
import io.xmake.lang.xmake.language.source.SemanticLocation

internal data class ImportScanRootEntry(
    val root: ImportScanRoot,
    val element: PsiElement,
)

internal object ImportScanRootProjection {

    fun rootAt(file: PsiFile, model: PsiScopeSnapshot, offset: Int): ImportScanRoot {
        val range = model.scriptSearchRootRangeAt(offset) ?: file.textRange
        return if (range == file.textRange) fileRoot(file, model) else scriptRoot(model, range)
    }

    fun scanEntries(file: PsiFile, model: PsiScopeSnapshot): List<ImportScanRootEntry> =
        buildList {
            add(ImportScanRootEntry(fileRoot(file, model), file))
            for (region in model.scriptContextRegions) {
                val element = region.resolve() ?: continue
                add(ImportScanRootEntry(scriptRoot(model, region.range), element))
            }
        }

    private fun fileRoot(file: PsiFile, model: PsiScopeSnapshot): ImportScanRoot =
        ImportScanRoot(
            id = "${file.textRange.startOffset}:${file.textRange.endOffset}:file",
            location = locationOf(model, file.textRange),
            isFileRoot = true,
        )

    private fun scriptRoot(model: PsiScopeSnapshot, range: TextRange): ImportScanRoot =
        ImportScanRoot(
            id = "${range.startOffset}:${range.endOffset}:script",
            location = locationOf(model, range),
            isFileRoot = false,
        )

    private fun locationOf(model: PsiScopeSnapshot, range: TextRange): SemanticLocation =
        SemanticLocation(
            fileIdentity = model.fileScope.fileIdentity,
            offset = range.startOffset,
            rangeStartOffset = range.startOffset,
            rangeEndOffset = range.endOffset,
        )
}
