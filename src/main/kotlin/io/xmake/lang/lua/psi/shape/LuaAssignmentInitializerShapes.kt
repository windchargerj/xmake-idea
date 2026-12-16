package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaVariableDefinition
import io.xmake.lang.lua.psi.LuaVariableList

internal object LuaAssignmentInitializerShapes {

    fun initializerExpression(identifier: LuaIdentifier): PsiElement? {
        val statement = PsiTreeUtil.getParentOfType(identifier, LuaStatement::class.java) ?: return null
        val values = PsiTreeUtil.getChildOfType(statement, LuaExpressionList::class.java) ?: return null
        val index = targets(values).indexOf(identifier)
        if (index < 0) return null
        return values.getExpressions().getOrNull(index)
    }

    /** A field or index occupies its slot even though it writes no bare name. */
    internal fun targets(values: LuaExpressionList): List<LuaIdentifier?> {
        val equals = PsiTreeUtil.skipWhitespacesAndCommentsBackward(values)
            ?.takeIf { it.text == "=" } ?: return emptyList()
        return when (val names = PsiTreeUtil.skipWhitespacesAndCommentsBackward(equals)) {
            is LuaAttributeNameList -> PsiTreeUtil.getChildrenOfTypeAsList(names, LuaIdentifier::class.java)
            is LuaVariableList -> PsiTreeUtil.getChildrenOfTypeAsList(names, LuaVariableDefinition::class.java)
                .map { variable ->
                    PsiTreeUtil.getChildOfType(variable, LuaIdentifier::class.java)
                        ?.takeIf(LuaIdentifierRoles::isAssignmentTarget)
                }
            else -> emptyList()
        }
    }
}
