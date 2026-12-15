package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.context.PsiDomainFileModel
import io.xmake.lang.xmake.language.source.SemanticLocation

internal data class ImportScanRootEntry(
    val root: ImportScanRoot,
    val element: PsiElement,
)

internal object ImportScanRootProjection {

    /** The scan root a place reads its imports through: the script region it is written in,
     *  or the whole file where no region of its own stands. */
    fun rootAt(file: PsiFile, model: PsiDomainFileModel, offset: Int): ImportScanRoot {
        val range = model.scriptSearchRootRangeAt(offset) ?: file.textRange
        return if (range == file.textRange) fileRoot(file, model) else scriptRoot(file, model, range)
    }

    fun scanEntries(file: PsiFile, model: PsiDomainFileModel): List<ImportScanRootEntry> =
        buildList {
            add(
                ImportScanRootEntry(
                    root = fileRoot(file, model),
                    element = file,
                ),
            )
            model.scriptContextRegions.forEach { contextRegion ->
                val element = contextRegion.resolve() ?: return@forEach
                add(
                    ImportScanRootEntry(
                        root = scriptRoot(file, model, contextRegion.range),
                        element = element,
                    ),
                )
            }
        }

    /** The root that is the file itself: every import of it is reachable everywhere in it. */
    private fun fileRoot(file: PsiFile, model: PsiDomainFileModel): ImportScanRoot =
        ImportScanRoot(
            id = "${file.textRange.startOffset}:${file.textRange.endOffset}:file",
            location = locationOf(model, file.textRange),
            isFileRoot = true,
        )

    /** The root of one script region of the file, which its imports bind into. */
    private fun scriptRoot(file: PsiFile, model: PsiDomainFileModel, range: TextRange): ImportScanRoot =
        ImportScanRoot(
            id = "${range.startOffset}:${range.endOffset}:script",
            location = locationOf(model, range),
            isFileRoot = false,
        )

    private fun locationOf(model: PsiDomainFileModel, range: TextRange): SemanticLocation =
        SemanticLocation(
            fileIdentity = model.fileScope.fileIdentity,
            offset = range.startOffset,
            rangeStartOffset = range.startOffset,
            rangeEndOffset = range.endOffset,
        )
}
