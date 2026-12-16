package io.xmake.lang.lua.psi

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.psi.ResolveState
import com.intellij.psi.scope.PsiScopeProcessor
import com.intellij.psi.util.PsiTreeUtil

internal object LuaLexicalDeclarations {
    private val BeforeOffsetKey = Key.create<Int>("lua.lexical.beforeOffset")
    private val IncludeRecoveredDeclarationsKey = Key.create<Boolean>("lua.lexical.includeRecoveredDeclarations")

    // Only resolver queries opt into parameters recovered from incomplete function headers.
    fun stateForResolvedDeclarations(state: ResolveState, beforeOffset: Int): ResolveState =
        state
            .put(BeforeOffsetKey, beforeOffset)
            .put(IncludeRecoveredDeclarationsKey, true)

    fun processScopeDeclarations(
        scope: PsiElement,
        processor: PsiScopeProcessor,
        state: ResolveState,
        lastParent: PsiElement?,
        place: PsiElement
    ): Boolean {
        val beforeOffset = state.get(BeforeOffsetKey) ?: place.textOffset
        val ownInitializer = ownInitializerOf(place, beforeOffset)
        val statements = directDeclarationStatements(scope, lastParent, place, beforeOffset)
        val declarations = statements.asSequence()
            .flatMap { PsiTreeUtil.findChildrenOfType(it, LuaIdentifier::class.java).asSequence() }
            .plus(forHeaderDeclarations(scope))
            .filter { it.textOffset < beforeOffset || it.isRecursiveFunctionNameAt(place) }
            .filter { LuaIdentifierRoles.isLexicalBinding(it) && LuaIdentifierRoles.declarationScope(it) == scope }
            .filterNot { ownInitializer != null && ownInitializer.hides(it) }
            .sortedByDescending { it.textOffset }

        return processor.process(declarations, state)
    }

    fun processFunctionBodyDeclarations(
        functionBody: LuaFunctionBody,
        processor: PsiScopeProcessor,
        state: ResolveState,
        lastParent: PsiElement?,
        place: PsiElement
    ): Boolean {
        val beforeOffset = state.get(BeforeOffsetKey) ?: place.textOffset
        val parameters = visibleParameters(
            functionBody,
            lastParent,
            place,
            beforeOffset,
            recover = state.get(IncludeRecoveredDeclarationsKey) == true
        )
        return processor.process(parameters.asSequence(), state)
    }

    private fun PsiScopeProcessor.process(declarations: Sequence<LuaIdentifier>, state: ResolveState): Boolean {
        for (declaration in declarations) {
            ProgressManager.checkCanceled()
            if (!execute(declaration, state)) return false
        }
        return true
    }

    // In `local x = x`, the initializer still reads the previous binding of x.
    private data class OwnInitializer(val statement: LuaStatement, val equalsOffset: Int) {
        fun hides(declaration: LuaIdentifier): Boolean =
            LuaIdentifierRoles.isLocalVariable(declaration) &&
                PsiTreeUtil.getParentOfType(declaration, LuaStatement::class.java) == statement &&
                declaration.textOffset < equalsOffset
    }

    private fun ownInitializerOf(place: PsiElement, beforeOffset: Int): OwnInitializer? {
        if (PsiTreeUtil.getParentOfType(place, LuaIdentifier::class.java, false) == null) return null

        val statement = PsiTreeUtil.getParentOfType(place, LuaStatement::class.java) ?: return null
        val initializer = PsiTreeUtil.getParentOfType(place, LuaExpressionList::class.java, false) ?: return null
        if (PsiTreeUtil.getParentOfType(initializer, LuaStatement::class.java) != statement) return null

        val equalsOffset = LuaPsiVisibleLeaves.findWithin(statement, "=")?.textRange?.startOffset ?: return null
        if (beforeOffset <= equalsOffset || beforeOffset > statement.textRange.endOffset) return null
        return OwnInitializer(statement, equalsOffset)
    }

    private fun directDeclarationStatements(
        scope: PsiElement,
        lastParent: PsiElement?,
        place: PsiElement,
        beforeOffset: Int
    ): List<LuaStatement> {
        val boundary = declarationBoundaryOffset(lastParent, beforeOffset)
        val statements = PsiTreeUtil.getChildrenOfTypeAsList(scope, LuaStatement::class.java)
            .filterTo(mutableListOf()) { it.textOffset < boundary }

        // A local function is already in scope inside its own body.
        if (lastParent is LuaStatement && lastParent.isLocalFunctionStatementContaining(place)) {
            statements += lastParent
        }
        return statements
    }

    private fun LuaIdentifier.isRecursiveFunctionNameAt(place: PsiElement): Boolean {
        if (!LuaIdentifierRoles.isBindableFunctionDeclarationName(this)) return false
        val statement = PsiTreeUtil.getParentOfType(this, LuaStatement::class.java) ?: return false
        return statement.isLocalFunctionStatementContaining(place)
    }

    private fun LuaStatement.isLocalFunctionStatementContaining(place: PsiElement): Boolean =
        LuaIdentifierRoles.isLocalFunctionDeclaration(this) && PsiTreeUtil.isAncestor(this, place, false)

    private fun declarationBoundaryOffset(lastParent: PsiElement?, beforeOffset: Int): Int {
        val range = lastParent?.textRange ?: return beforeOffset
        return if (beforeOffset < range.endOffset) range.startOffset else beforeOffset
    }

    private fun forHeaderDeclarations(scope: PsiElement): Sequence<LuaIdentifier> {
        val parentStatement = PsiTreeUtil.getParentOfType(scope, LuaStatement::class.java, true)
        if (scope !is LuaBlock || parentStatement == null || !LuaIdentifierRoles.isForStatement(parentStatement)) {
            return emptySequence()
        }
        return PsiTreeUtil.findChildrenOfType(parentStatement, LuaIdentifier::class.java)
            .asSequence()
            .filter { it.textOffset < scope.textRange.startOffset }
    }

    private fun visibleParameters(
        functionBody: LuaFunctionBody,
        lastParent: PsiElement?,
        place: PsiElement,
        beforeOffset: Int,
        recover: Boolean
    ): List<LuaIdentifier> {
        val boundary = minOf(beforeOffset, declarationBoundaryOffset(lastParent, beforeOffset))
        val list = PsiTreeUtil.findChildOfType(functionBody, LuaParameterList::class.java)
        if (list != null) {
            if (lastParent == list || PsiTreeUtil.isAncestor(list, place, false)) return emptyList()
            if (!recover && !isCompleteParameterList(functionBody, list)) return emptyList()

            val parameters = PsiTreeUtil.findChildrenOfType(list, LuaIdentifier::class.java)
                .filter { it.textOffset < boundary }
                .sortedByDescending { it.textOffset }
            if (parameters.isNotEmpty()) return parameters
        }

        // Recovery can leave the parameter names outside the function body in the PSI tree.
        return if (recover) detachedParameters(functionBody, place, boundary) else emptyList()
    }

    private fun isCompleteParameterList(functionBody: LuaFunctionBody, parameterList: LuaParameterList): Boolean {
        val lastParameterLeaf = LuaPsiVisibleLeaves.lastWithin(parameterList) ?: return false
        return LuaPsiVisibleLeaves.nextWithin(lastParameterLeaf, functionBody)?.text == ")"
    }

    private fun detachedParameters(
        functionBody: LuaFunctionBody,
        place: PsiElement,
        boundary: Int
    ): List<LuaIdentifier> {
        if (!PsiTreeUtil.isAncestor(functionBody, place, false)) return emptyList()
        val statement = PsiTreeUtil.getParentOfType(functionBody, LuaStatement::class.java) ?: return emptyList()
        val functionKeyword = LuaPsiVisibleLeaves.firstWithin(statement)
            ?.takeIf { it.text == "function" }
            ?: return emptyList()
        val openParen = LuaPsiVisibleLeaves.nextWithin(functionKeyword, statement)
            ?.takeIf { it.text == "(" }
            ?: return emptyList()

        return visibleLeavesAfter(openParen, statement)
            .takeWhile { it.text != ")" && it.textOffset < functionBody.textRange.startOffset }
            .mapNotNull { PsiTreeUtil.getParentOfType(it, LuaIdentifier::class.java, false) }
            .filter { it.textOffset < boundary }
            .distinct()
            .sortedByDescending { it.textOffset }
            .toList()
    }

    private fun visibleLeavesAfter(start: PsiElement, scope: PsiElement): Sequence<PsiElement> =
        generateSequence(LuaPsiVisibleLeaves.nextWithin(start, scope)) { current ->
            LuaPsiVisibleLeaves.nextWithin(current, scope)
        }
}
