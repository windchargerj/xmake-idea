package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.location.storedFileOrNull

internal object DescriptionGlobals {

    fun sourceBefore(place: PsiElement, name: String): DescriptionSource? =
        DescriptionModel.forPlace(place)?.globalWritesBefore(place.storedFileOrNull()?.virtualFile, place.textOffset)
            ?.firstOrNull { it.identifier.name == name }?.file

    fun declarationBefore(place: PsiElement, name: String): LuaIdentifier? =
        writesBefore(place, place.textOffset).firstOrNull { it.name == name }

    fun declarationsBefore(place: PsiElement): List<LuaIdentifier> =
        writesBefore(place, place.textOffset).distinctBy { it.name }.toList().asReversed()

    fun writesBefore(place: PsiElement, offset: Int): Sequence<LuaIdentifier> {
        val model = DescriptionModel.forPlace(place) ?: return LuaNameVisibility.environmentWritesBefore(place, offset)
        val source = place.storedFileOrNull()?.virtualFile
        val writes = model.globalWritesBefore(source, offset).map { it.identifier }
        if (model.files.any { it.virtualFile == source }) return writes

        // A file outside the load graph has no project checkpoint for its own edits.
        return LuaNameVisibility.environmentWritesBefore(place, offset) + writes
    }

    /** Static candidates include uncertain branches and loops but skip function bodies. */
    fun byName(psi: PsiFile): Map<String, PsiElement> =
        PsiTreeUtil.findChildrenOfType(psi, LuaStatement::class.java).asSequence()
            .filter { PsiTreeUtil.getParentOfType(it, LuaFunctionBody::class.java) == null }
            .filterNot(::isDefinitelyNotExecuted)
            .flatMap { LuaNameVisibility.environmentWrites(it) }
            .sortedBy { it.textOffset }
            .associateBy { it.name }

    /** Whether an enclosing if branch is proven unreachable. */
    fun isDefinitelyNotExecuted(element: PsiElement): Boolean {
        var current: PsiElement? = element
        while (current != null && current !is LuaChunk) {
            val block = current as? LuaBlock
            val statement = block?.parent as? LuaStatement
            if (statement != null) {
                val flow = LuaLiteralBranches.of(statement) as? LuaLiteralBranches.If
                if (flow?.branches?.any { it.block == block && it.verdict == LuaLiteralBranches.Verdict.NEVER } == true) {
                    return true
                }
            }
            current = current.parent
        }
        return false
    }
}
