package io.xmake.lang.xmake.analysis.script.imports

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaVariableList

internal object ImportReturnCaptureAliasExtractor {

    fun extract(call: LuaFunctionCall): String? {
        val statement = PsiTreeUtil.getParentOfType(call, LuaStatement::class.java) ?: return null
        val variableList = PsiTreeUtil.findChildOfType(statement, LuaVariableList::class.java)
        val expressionList = PsiTreeUtil.findChildOfType(statement, LuaExpressionList::class.java)

        if (variableList != null && expressionList != null) {
            extractFromLists(call, variableList, expressionList)?.let { return it }
        }

        return extractByOffsets(call, statement)
    }

    private fun extractFromLists(
        call: LuaFunctionCall,
        variableList: LuaVariableList,
        expressionList: LuaExpressionList
    ): String? {
        val returnCaptureCandidates = returnCaptureNameCandidates(
            statement = PsiTreeUtil.getParentOfType(variableList, LuaStatement::class.java),
            variableList = variableList
        )
        if (returnCaptureCandidates.isEmpty()) {
            return null
        }

        val expressions = expressionList.getExpressions()
        val expressionIndex = expressions.indexOfFirst { expression ->
            expression.textRange.contains(call.textRange)
        }
        if (expressionIndex < 0) {
            return null
        }

        return returnCaptureCandidates.getOrNull(expressionIndex)?.text
    }

    private fun extractByOffsets(call: LuaFunctionCall, statement: LuaStatement): String? {
        val eqLeaf = LuaPsiVisibleLeaves.findWithin(statement, "=") ?: return null
        val eqOffset = eqLeaf.textRange.startOffset
        if (eqOffset < 0) {
            return null
        }

        val lhsReturnCaptureCandidates = returnCaptureNameCandidates(statement = statement)
            .filter { it.textOffset < eqOffset }
        if (lhsReturnCaptureCandidates.isEmpty()) {
            return null
        }

        val rhsExpressions = PsiTreeUtil.findChildrenOfType(statement, LuaExpression::class.java)
            .asSequence()
            .filter { expression -> expression.textRange.startOffset > eqOffset }
            .sortedBy { it.textOffset }
            .toList()
        val expressionIndex = rhsExpressions.indexOfFirst { expression ->
            expression.textRange.contains(call.textRange)
        }
        if (expressionIndex < 0) {
            return null
        }

        return lhsReturnCaptureCandidates.getOrNull(expressionIndex)?.text
    }

    private fun returnCaptureNameCandidates(
        statement: LuaStatement?,
        variableList: LuaVariableList? = null
    ): List<LuaIdentifier> {
        val attributeNameList = statement
            ?.let { PsiTreeUtil.getChildOfType(it, LuaAttributeNameList::class.java) }
        if (attributeNameList != null) {
            return PsiTreeUtil.findChildrenOfType(attributeNameList, LuaIdentifier::class.java)
                .filter { it.parent == attributeNameList }
                .sortedBy { it.textOffset }
        }

        val root = variableList ?: statement ?: return emptyList()
        return PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java)
            .asSequence()
            .sortedBy { it.textOffset }
            .toList()
    }
}
