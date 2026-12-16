package io.xmake.lang.xmake.analysis.imports.lookup.cache

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.language.XMakeFile

/** The use site in the file being searched. A null place requests the whole file. */
internal class ImportLookupPosition(file: XMakeFile, place: PsiElement?) {
    val useSite = place?.let { elementInFile(file, it) }
    val offset = useSite?.textOffset ?: file.textOffset

    private fun elementInFile(file: XMakeFile, place: PsiElement): PsiElement {
        return when {
            place.containingFile == file -> place
            file.textLength <= 0 -> file
            else -> {
                val offset = place.textOffset.coerceIn(0, file.textLength - 1)
                file.findElementAt(offset) ?: file
            }
        }
    }
}
