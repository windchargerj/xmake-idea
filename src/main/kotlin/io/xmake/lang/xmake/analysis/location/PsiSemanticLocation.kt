package io.xmake.lang.xmake.analysis.location

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation

internal fun PsiElement.toRequiredSemanticLocation(): SemanticLocation {
    val range = textRange
    val offset = textOffset.takeIf { it >= 0 } ?: range.startOffset.coerceAtLeast(0)
    return SemanticLocation(
        fileIdentity = semanticFileIdentity(),
        offset = offset,
        rangeStartOffset = range.startOffset,
        rangeEndOffset = range.endOffset
    )
}

internal fun PsiElement?.toSemanticLocation(): SemanticLocation? {
    val element = this ?: return null
    val range = element.textRange ?: return null
    val offset = element.textOffset.takeIf { it >= 0 } ?: range.startOffset.coerceAtLeast(0)
    return SemanticLocation(
        fileIdentity = element.semanticFileIdentity(),
        offset = offset,
        rangeStartOffset = range.startOffset,
        rangeEndOffset = range.endOffset
    )
}

internal fun PsiElement.semanticFileIdentity(): FileIdentity =
    FileIdentity(semanticFileIdentityOrNull() ?: "<unknown>")

/** Diagnostics prefer the virtual path and fall back to the PSI file name. */
internal fun PsiElement.semanticFileIdentityOrNull(): String? {
    val file = containingFile ?: return null
    return file.virtualFile?.path?.takeIf(String::isNotBlank)
        ?: file.name?.takeIf(String::isNotBlank)
}

/** Completion copies may only have a virtual file through their original PSI. */
internal fun PsiElement.storedFileOrNull(): PsiFile? {
    val file = containingFile?.takeIf { it.isValid } ?: return null
    if (file.virtualFile != null) return file
    return file.originalFile.takeIf { it.isValid && it.virtualFile != null }
}
