package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.context.withScopeSnapshot

internal object PsiImportScanRootQuery {

    fun rootAt(element: PsiElement): ImportScanRoot =
        element.withScopeSnapshot { file, snapshot ->
            ImportScanRootProjection.rootAt(file, snapshot, element.textRange.startOffset)
        }

    internal fun scanEntries(file: PsiFile): List<ImportScanRootEntry> =
        file.withScopeSnapshot(ImportScanRootProjection::scanEntries)
}
