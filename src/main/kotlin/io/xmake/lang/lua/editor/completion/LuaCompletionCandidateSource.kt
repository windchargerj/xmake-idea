package io.xmake.lang.lua.editor.completion

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.VisibleDeclarationQuery
import io.xmake.lang.lua.analysis.VisibleDeclarationSemantics
import io.xmake.lang.lua.parser.luaKeywordTexts
import io.xmake.lang.lua.psi.LuaFile
import io.xmake.lang.lua.psi.LuaIdentifier

internal object LuaCompletionCandidateSource {

    fun keywords(): List<String> = luaKeywordTexts()

    /** The labels a `goto` before the place names; null where the place does not follow a
     *  `goto`: there only label names are valid, so the lookup stops even when none is
     *  visible. */
    fun labelsAfterGoto(place: PsiElement): List<String>? {
        if (PsiTreeUtil.prevVisibleLeaf(place)?.text != "goto" && place.text != "goto") {
            return null
        }
        return LuaLabelVisibility.visibleLabelNames(place)
    }

    fun visibleDeclarations(
        file: LuaFile?,
        place: PsiElement?
    ): List<VisibleDeclarationSemantics> {
        val sourcePlace = normalizeCompletionPlace(file, place) ?: return emptyList()
        val beforeOffset = resolveVisibleDeclarationCompletionOffset(file, place) ?: return emptyList()
        return VisibleDeclarationQuery.visibleDeclarations(sourcePlace, beforeOffset)
    }

    private fun normalizeCompletionPlace(file: LuaFile?, place: PsiElement?): PsiElement? {
        val sourcePlace = place ?: return null
        val targetFile = when {
            file == null || sourcePlace.containingFile == file -> sourcePlace.containingFile
            file.textLength <= 0 -> file
            else -> file
        }
        if (targetFile == null || targetFile.textLength <= 0) {
            return targetFile
        }

        val offset = sourcePlace.textOffset.coerceIn(0, targetFile.textLength - 1)
        val mappedLeaf = targetFile.findElementAt(offset) ?: return targetFile
        val anchorLeaf = if (mappedLeaf.text.isBlank()) {
            PsiTreeUtil.prevVisibleLeaf(mappedLeaf) ?: PsiTreeUtil.nextVisibleLeaf(mappedLeaf) ?: mappedLeaf
        } else {
            mappedLeaf
        }
        return PsiTreeUtil.getParentOfType(anchorLeaf, LuaIdentifier::class.java, false) ?: anchorLeaf
    }

    private fun resolveVisibleDeclarationCompletionOffset(file: LuaFile?, place: PsiElement?): Int? {
        val sourcePlace = place ?: return null
        return when {
            file == null || sourcePlace.containingFile == file -> sourcePlace.textOffset
            file.textLength <= 0 -> 0
            else -> sourcePlace.textOffset.coerceIn(0, file.textLength)
        }
    }
}
