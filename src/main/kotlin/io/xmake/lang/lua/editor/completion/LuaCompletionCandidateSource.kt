package io.xmake.lang.lua.editor.completion

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaEnvironment
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.parser.luaKeywordTexts
import io.xmake.lang.lua.psi.LuaFile
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles

internal enum class LuaNameKind {
    LOCAL_VARIABLE, PARAMETER, LOCAL_FUNCTION, GLOBAL_VARIABLE, GLOBAL_FUNCTION
}

internal data class LuaNameCompletion(
    val name: String,
    val kind: LuaNameKind,
) {
    init {
        require(name.isNotBlank()) { "name must not be blank" }
    }
}

internal object LuaCompletionCandidateSource {

    fun keywords(): List<String> = luaKeywordTexts()

    /** After `goto`, even an empty label list must stop other completion sources. */
    fun labelsAfterGoto(place: PsiElement): List<String>? {
        if (PsiTreeUtil.prevVisibleLeaf(place)?.text != "goto" && place.text != "goto") {
            return null
        }
        return LuaLabelVisibility.visibleLabelNames(place)
    }

    fun visibleNames(
        file: LuaFile?,
        place: PsiElement?,
        environment: LuaEnvironment? = LuaEnvironment.FILE
    ): List<LuaNameCompletion> {
        if (place == null) return emptyList()
        val sameFile = file == null || place.containingFile == file
        val target = if (sameFile) place.containingFile else file
        if (target == null) return emptyList()

        // Map the completion copy back to the source. The query may be at EOF,
        // but its scope must come from an actual leaf when one exists.
        val beforeOffset = if (sameFile) place.textOffset else place.textOffset.coerceIn(0, target.textLength)
        val anchor = completionAnchor(target, beforeOffset)
        return LuaNameVisibility.visibleBindings(anchor, beforeOffset, environment).map { binding ->
            // Resolved writes to locals already point at the lexical declaration.
            val kind = when {
                LuaIdentifierRoles.isBareFunctionAssignment(binding) -> LuaNameKind.GLOBAL_FUNCTION
                LuaIdentifierRoles.isAssignmentTarget(binding) -> LuaNameKind.GLOBAL_VARIABLE
                LuaIdentifierRoles.isParameter(binding) -> LuaNameKind.PARAMETER
                LuaIdentifierRoles.isFunctionDeclarationName(binding) -> LuaNameKind.LOCAL_FUNCTION
                else -> LuaNameKind.LOCAL_VARIABLE
            }
            LuaNameCompletion(binding.name, kind)
        }
    }

    private fun completionAnchor(targetFile: PsiFile, beforeOffset: Int): PsiElement {
        if (targetFile.textLength == 0) return targetFile
        val offset = beforeOffset.coerceIn(0, targetFile.textLength - 1)
        val mappedLeaf = targetFile.findElementAt(offset) ?: return targetFile
        val anchorLeaf = if (mappedLeaf.text.isBlank()) {
            PsiTreeUtil.prevVisibleLeaf(mappedLeaf) ?: PsiTreeUtil.nextVisibleLeaf(mappedLeaf) ?: mappedLeaf
        } else {
            mappedLeaf
        }
        return PsiTreeUtil.getParentOfType(anchorLeaf, LuaIdentifier::class.java, false) ?: anchorLeaf
    }
}
