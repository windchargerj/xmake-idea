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

    /** The state of the resolver's walk: the offset the query asks before, and the read on
     *  recovered parameters, which a raw `processDeclarations` walk never publishes. */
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
        for (declaration in declarationsInScope(scope, place, lastParent, beforeOffset, ownInitializer)) {
            ProgressManager.checkCanceled()
            if (!processor.execute(declaration, state)) {
                return false
            }
        }
        return true
    }

    fun processFunctionBodyDeclarations(
        functionBody: LuaFunctionBody,
        processor: PsiScopeProcessor,
        state: ResolveState,
        lastParent: PsiElement?,
        place: PsiElement
    ): Boolean {
        val beforeOffset = state.get(BeforeOffsetKey) ?: place.textOffset
        val parameters = if (state.get(IncludeRecoveredDeclarationsKey) == true) {
            recoveredParameterDeclarations(functionBody, lastParent, place, beforeOffset)
        } else {
            publishedParameterDeclarations(functionBody, lastParent, place, beforeOffset)
        }
        for (parameter in parameters) {
            ProgressManager.checkCanceled()
            if (!processor.execute(parameter, state)) {
                return false
            }
        }
        return true
    }

    /** The statement [place] sits in and the offset of its `=`, when the place lies in the
     *  initializer of that statement past the `=`. The names the statement declares stay
     *  hidden from it: a use inside the initializer reads the name's older binding. */
    private fun ownInitializerOf(place: PsiElement, beforeOffset: Int): OwnInitializer? {
        if (place !is LuaIdentifier &&
            PsiTreeUtil.getParentOfType(place, LuaIdentifier::class.java, false) == null
        ) {
            return null
        }

        val statement = PsiTreeUtil.getParentOfType(place, LuaStatement::class.java) ?: return null
        val initializer = PsiTreeUtil.getParentOfType(place, LuaExpressionList::class.java, false)
            ?: return null
        if (PsiTreeUtil.getParentOfType(initializer, LuaStatement::class.java) != statement) {
            return null
        }

        val eqLeaf = LuaPsiVisibleLeaves.findWithin(statement, "=") ?: return null
        if (beforeOffset <= eqLeaf.textRange.startOffset || beforeOffset > statement.textRange.endOffset) {
            return null
        }
        return OwnInitializer(statement, eqLeaf.textRange.startOffset)
    }

    private data class OwnInitializer(val statement: LuaStatement, val boundaryOffset: Int)

    private fun declarationsInScope(
        scope: PsiElement,
        place: PsiElement,
        lastParent: PsiElement?,
        beforeOffset: Int,
        ownInitializer: OwnInitializer?
    ): List<LuaIdentifier> {
        val boundaryOffset = declarationBoundaryOffset(lastParent, beforeOffset)
        return directDeclarationStatements(scope, boundaryOffset, lastParent, place)
            .asSequence()
            .flatMap { PsiTreeUtil.findChildrenOfType(it, LuaIdentifier::class.java).asSequence() }
            .plus(forHeaderDeclarations(scope))
            .filter { it.textOffset < beforeOffset || it.isSameLocalFunctionDeclarationAsPlace(place) }
            .filter { isScopeDeclaration(it, scope) }
            .filterNot { ownInitializer != null && it.isShadowedByOwnInitializer(ownInitializer) }
            .sortedByDescending { it.textOffset }
            .toList()
    }

    private fun declarationBoundaryOffset(lastParent: PsiElement?, beforeOffset: Int): Int {
        val lastParentRange = lastParent?.textRange ?: return beforeOffset
        if (beforeOffset >= lastParentRange.endOffset) {
            return beforeOffset
        }
        return lastParentRange.startOffset
    }

    private fun directDeclarationStatements(
        scope: PsiElement,
        boundaryOffset: Int,
        lastParent: PsiElement?,
        place: PsiElement
    ): List<LuaStatement> {
        val statements = PsiTreeUtil.getChildrenOfTypeAsList(scope, LuaStatement::class.java)
            .filter { it.textOffset < boundaryOffset }
            .toMutableList()
        val lastParentStatement = lastParent as? LuaStatement
        if (lastParentStatement != null && lastParentStatement.isLocalFunctionStatementContaining(place)) {
            statements += lastParentStatement
        }
        return statements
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

    /** The parameters a raw `processDeclarations` walk publishes: those of a complete
     *  parameter list, never the ones recovery guesses. */
    private fun publishedParameterDeclarations(
        functionBody: LuaFunctionBody,
        lastParent: PsiElement?,
        place: PsiElement,
        beforeOffset: Int
    ): List<LuaIdentifier> {
        val parameterList = PsiTreeUtil.findChildOfType(functionBody, LuaParameterList::class.java)
            ?: return emptyList()
        if (lastParent == parameterList || PsiTreeUtil.isAncestor(parameterList, place, false)) {
            return emptyList()
        }
        val parameters = parametersFromList(parameterList, lastParent, beforeOffset)
        return parameters.takeIf {
            parameters.isNotEmpty() && isCompleteParameterList(functionBody, parameterList)
        } ?: emptyList()
    }

    /** The parameters the resolver reads: a list still being written contributes what it
     *  holds, and a header whose list never made it through recovery is rebuilt from text. */
    private fun recoveredParameterDeclarations(
        functionBody: LuaFunctionBody,
        lastParent: PsiElement?,
        place: PsiElement,
        beforeOffset: Int
    ): List<LuaIdentifier> {
        val parameterList = PsiTreeUtil.findChildOfType(functionBody, LuaParameterList::class.java)
            ?: return recoveredDetachedParameterDeclarations(functionBody, lastParent, place, beforeOffset)
        if (lastParent == parameterList || PsiTreeUtil.isAncestor(parameterList, place, false)) {
            return emptyList()
        }
        return parametersFromList(parameterList, lastParent, beforeOffset)
            .ifEmpty { recoveredDetachedParameterDeclarations(functionBody, lastParent, place, beforeOffset) }
    }

    private fun parametersFromList(
        parameterList: LuaParameterList,
        lastParent: PsiElement?,
        beforeOffset: Int
    ): List<LuaIdentifier> {
        val boundaryOffset = declarationBoundaryOffset(lastParent, beforeOffset)
        return PsiTreeUtil.findChildrenOfType(parameterList, LuaIdentifier::class.java)
            .asSequence()
            .filter { it.textOffset < beforeOffset }
            .filter { it.textOffset < boundaryOffset }
            .sortedByDescending { it.textOffset }
            .toList()
    }

    private fun isCompleteParameterList(functionBody: LuaFunctionBody, parameterList: LuaParameterList): Boolean {
        val lastParameterLeaf = LuaPsiVisibleLeaves.lastWithin(parameterList) ?: return false
        return LuaPsiVisibleLeaves.nextWithin(lastParameterLeaf, functionBody)?.text == ")"
    }

    private fun recoveredDetachedParameterDeclarations(
        functionBody: LuaFunctionBody,
        lastParent: PsiElement?,
        place: PsiElement,
        beforeOffset: Int
    ): List<LuaIdentifier> {
        if (!PsiTreeUtil.isAncestor(functionBody, place, false)) {
            return emptyList()
        }
        val statement = PsiTreeUtil.getParentOfType(functionBody, LuaStatement::class.java) ?: return emptyList()
        val functionKeyword = LuaPsiVisibleLeaves.firstWithin(statement)
            ?.takeIf { it.text == "function" }
            ?: return emptyList()
        val openParen = LuaPsiVisibleLeaves.nextWithin(functionKeyword, statement)
            ?.takeIf { it.text == "(" }
            ?: return emptyList()

        val boundaryOffset = declarationBoundaryOffset(lastParent, beforeOffset)
        return visibleLeavesAfter(openParen, statement)
            .takeWhile { it.text != ")" && it.textOffset < functionBody.textRange.startOffset }
            .mapNotNull { leaf ->
                (leaf as? LuaIdentifier)
                    ?: PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false)
            }
            .filter { it.textOffset < beforeOffset }
            .filter { it.textOffset < boundaryOffset }
            .distinct()
            .sortedByDescending { it.textOffset }
            .toList()
    }

    private fun visibleLeavesAfter(start: PsiElement, scope: PsiElement): Sequence<PsiElement> =
        generateSequence(LuaPsiVisibleLeaves.nextWithin(start, scope)) { current ->
            LuaPsiVisibleLeaves.nextWithin(current, scope)
        }

    private fun isScopeDeclaration(element: LuaIdentifier, scope: PsiElement): Boolean {
        return LuaIdentifierRoles.isDeclaration(element) && LuaIdentifierRoles.declarationScope(element) == scope
    }

    private fun LuaIdentifier.isSameLocalFunctionDeclarationAsPlace(place: PsiElement): Boolean {
        if (!LuaIdentifierRoles.isBindableFunctionDeclarationName(this)) {
            return false
        }
        val statement = PsiTreeUtil.getParentOfType(this, LuaStatement::class.java) ?: return false
        return statement.isLocalFunctionStatementContaining(place)
    }

    private fun LuaStatement.isLocalFunctionStatementContaining(place: PsiElement): Boolean =
        LuaIdentifierRoles.isLocalFunctionDeclaration(this) &&
            PsiTreeUtil.isAncestor(this, place, false)

    private fun LuaIdentifier.isShadowedByOwnInitializer(ownInitializer: OwnInitializer): Boolean =
        LuaIdentifierRoles.isLocalVariable(this) &&
            PsiTreeUtil.getParentOfType(this, LuaStatement::class.java) == ownInitializer.statement &&
            textOffset < ownInitializer.boundaryOffset
}
