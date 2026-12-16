package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaVariableDefinition
import io.xmake.lang.lua.psi.LuaVariableList

internal object LuaAssignmentInitializerShapes {

    fun initializerExpression(identifier: LuaIdentifier): PsiElement? {
        val statement = PsiTreeUtil.getParentOfType(identifier, LuaStatement::class.java) ?: return null
        return writes(statement).firstOrNull { it.bareName == identifier }?.value
    }

    internal fun writes(statement: LuaStatement): List<LuaNameWrite> {
        val locals = PsiTreeUtil.getChildOfType(statement, LuaAttributeNameList::class.java)
        if (locals != null) {
            val values = statement.initializers()
            return PsiTreeUtil.getChildrenOfTypeAsList(locals, LuaIdentifier::class.java).mapIndexed { index, name ->
                LuaNameWrite(statement, listOf(name), values.getOrNull(index))
            }
        }
        val variables = PsiTreeUtil.getChildOfType(statement, LuaVariableList::class.java) ?: return emptyList()
        val values = statement.initializers()
        // An index or dynamic receiver still consumes its position on the right.
        return PsiTreeUtil.getChildrenOfTypeAsList(variables, LuaVariableDefinition::class.java)
            .mapIndexedNotNull { index, variable ->
                val path = variable.dottedPath() ?: return@mapIndexedNotNull null
                LuaNameWrite(statement, path, values.getOrNull(index))
            }
    }

    private fun LuaStatement.initializers() =
        PsiTreeUtil.getChildOfType(this, LuaExpressionList::class.java)?.getExpressions().orEmpty()

    private fun LuaVariableDefinition.dottedPath(): List<LuaIdentifier>? {
        var name = LuaPsiVisibleLeaves.firstWithin(this) as? LuaIdentifier ?: return null
        val path = mutableListOf(name)
        while (true) {
            val dot = LuaPsiVisibleLeaves.nextWithin(name, this) ?: return path
            if (dot.text != ".") return null
            name = LuaPsiVisibleLeaves.nextWithin(dot, this) as? LuaIdentifier ?: return null
            path += name
        }
    }
}
