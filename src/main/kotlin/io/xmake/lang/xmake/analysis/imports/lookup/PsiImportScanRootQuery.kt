package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.context.PsiDomainModelCache

internal object PsiImportScanRootQuery {

    fun rootAt(element: PsiElement): ImportScanRoot =
        PsiDomainModelCache.read {
            val file = element.containingFile ?: error("Element has no containing file")
            ImportScanRootProjection.rootAt(
                file = file,
                model = PsiDomainModelCache.modelInternal(file),
                offset = element.textRange.startOffset,
            )
        }

    internal fun scanEntries(file: PsiFile): List<ImportScanRootEntry> =
        PsiDomainModelCache.read {
            ImportScanRootProjection.scanEntries(
                file = file,
                model = PsiDomainModelCache.modelInternal(file),
            )
        }
}
