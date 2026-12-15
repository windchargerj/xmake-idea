package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaVariableDefinition
import io.xmake.lang.lua.psi.LuaVariableList

internal object LuaAssignmentInitializerShapes {

    fun initializerExpression(identifier: LuaIdentifier): PsiElement? {
        val statement = PsiTreeUtil.getParentOfType(identifier, LuaStatement::class.java) ?: return null
        val eqLeaf = LuaPsiVisibleLeaves.findWithin(statement, "=") ?: return null

        val expressionList = PsiTreeUtil.getChildOfType(statement, LuaExpressionList::class.java)
        if (expressionList == null || expressionList.textRange.startOffset < eqLeaf.textRange.endOffset) {
            return null
        }

        val variables = initializerVariables(identifier, statement) ?: return null
        val variableIndex = variables.indexOf(identifier)
        if (variableIndex < 0) {
            return null
        }

        return expressionList.getExpressions().getOrNull(variableIndex)
    }

    private fun initializerVariables(
        identifier: LuaIdentifier,
        statement: LuaStatement
    ): List<LuaIdentifier?>? {
        if (LuaIdentifierRoles.isLocalVariable(identifier)) {
            val attributeNameList = PsiTreeUtil.getChildOfType(statement, LuaAttributeNameList::class.java)
                ?: return null
            return PsiTreeUtil.findChildrenOfType(attributeNameList, LuaIdentifier::class.java)
                .filter { it.parent == attributeNameList }
        }

        val variableList = PsiTreeUtil.getChildOfType(statement, LuaVariableList::class.java)
            ?: return null
        return PsiTreeUtil.getChildrenOfTypeAsList(variableList, LuaVariableDefinition::class.java)
            .map { variable ->
                (LuaPsiVisibleLeaves.firstWithin(variable) as? LuaIdentifier)
                    ?.takeIf(LuaIdentifierRoles::isAssignmentTarget)
            }
    }
}
