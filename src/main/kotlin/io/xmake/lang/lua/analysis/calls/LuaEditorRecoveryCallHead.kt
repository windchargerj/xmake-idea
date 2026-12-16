package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement

internal val LuaIdentifier.isEditorRecoveryCallHead: Boolean
    get() {
        if (LuaIdentifierRoles.isFunctionCall(this) ||
            LuaIdentifierRoles.hasFunctionDefinitionParent(this) ||
            LuaIdentifierRoles.isFunctionDeclarationName(this) ||
            LuaIdentifierRoles.isAssignmentTarget(this) ||
            LuaIdentifierRoles.isLocalVariable(this) ||
            LuaIdentifierRoles.isParameter(this) ||
            LuaIdentifierRoles.isLabel(this) ||
            LuaIdentifierRoles.isGotoLabelReference(this) ||
            LuaIdentifierRoles.isTableKey(this) ||
            LuaIdentifierRoles.isTableFieldAccess(this)
        ) {
            return false
        }

        val statement = PsiTreeUtil.getParentOfType(this, LuaStatement::class.java) ?: return false
        if (LuaPsiVisibleLeaves.firstWithin(statement) != this) {
            return false
        }

        return LuaPsiVisibleLeaves.nextWithin(this, statement) == null
    }
