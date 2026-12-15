package io.xmake.lang.xmake.analysis.location

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile

/** The file as stored: the one this element is in, or the one the copy the platform hands a
 *  completion position stands for. Null for a file the IDE holds nowhere, such as one a walk
 *  parsed on demand. */
internal fun PsiElement.storedFileOrNull(): PsiFile? {
    val file = containingFile?.takeIf { it.isValid } ?: return null
    if (file.virtualFile != null) return file
    return file.originalFile.takeIf { it.isValid && it.virtualFile != null }
}
