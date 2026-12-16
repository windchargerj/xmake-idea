package io.xmake.lang.xmake.analysis.imports.syntax

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaVariableList

/** In `local j = import("json", {alias = "codec"})`, the assignment target is `j`. */
internal object ImportAssignment {

    fun targetName(call: LuaFunctionCall): String? {
        val statement = PsiTreeUtil.getParentOfType(call, LuaStatement::class.java) ?: return null
        val expressions = PsiTreeUtil.getChildOfType(statement, LuaExpressionList::class.java)
            ?: return targetNameByOffset(call, statement)
        val locals = PsiTreeUtil.getChildOfType(statement, LuaAttributeNameList::class.java)
        val variables = PsiTreeUtil.getChildOfType(statement, LuaVariableList::class.java)
        if (locals == null && variables == null) return targetNameByOffset(call, statement)

        // Only outer expressions occupy slots. Nested arguments and <const> attributes do not.
        val slot = expressions.getExpressions().indexOfFirst { it.textRange.contains(call.textRange) }
        return assignmentNames(locals, variables ?: statement).getOrNull(slot)?.text
    }

    private fun targetNameByOffset(call: LuaFunctionCall, statement: LuaStatement): String? {
        val equals = LuaPsiVisibleLeaves.findWithin(statement, "=") ?: return null
        val offset = equals.textRange.startOffset
        if (offset < 0) return null

        val locals = PsiTreeUtil.getChildOfType(statement, LuaAttributeNameList::class.java)
        val names = assignmentNames(locals, statement).filter { it.textOffset < offset }
        if (names.isEmpty()) return null

        val slot = PsiTreeUtil.findChildrenOfType(statement, LuaExpression::class.java)
            .filter { it.textRange.startOffset > offset }
            .sortedBy { it.textOffset }
            .indexOfFirst { it.textRange.contains(call.textRange) }
        return names.getOrNull(slot)?.text
    }

    private fun assignmentNames(locals: LuaAttributeNameList?, fallback: PsiElement): List<LuaIdentifier> =
        PsiTreeUtil.findChildrenOfType(locals ?: fallback, LuaIdentifier::class.java)
            .filter { locals == null || it.parent == locals }
            .sortedBy { it.textOffset }
}
