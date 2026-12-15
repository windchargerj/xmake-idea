package io.xmake.lang.lua.psi

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil

/** The kind of name an identifier binds, what [LuaIdentifierRoles.declarationKind] decides. */
enum class IdentifierDeclarationKind {
    PARAMETER,
    LOCAL_VARIABLE,
    FUNCTION,
    LABEL,
    UNKNOWN
}

object LuaIdentifierRoles {
    private data class ForLoopContext(
        val statement: LuaStatement,
        val loopBody: LuaBlock
    )

    private data class LocalFunctionDeclarationTokens(
        val localKeyword: PsiElement,
        val functionKeyword: PsiElement
    )

    private val unresolvedVariableExclusions = arrayOf<(LuaIdentifier) -> Boolean>(
        ::isFunctionDefinition,
        ::isFunctionDeclarationName,
        ::isFunctionDeclarationPathComponent,
        ::isAssignmentTarget,
        ::isLocalAttributeName,
        ::isLocalVariable,
        ::isParameter,
        ::isLabel,
        ::isGotoLabelReference,
        ::isTableKey,
        ::isTableFieldAccess,
        ::isFunctionCall
    )

    /** The kind of name [element] binds: a local variable, a parameter, the name a function
     *  declaration binds, or a label. Null where it binds nothing; the pieces of a qualified
     *  function declaration bind no scope name, so they stay null. */
    fun declarationKind(element: LuaIdentifier): IdentifierDeclarationKind? =
        when {
            isLabel(element) -> IdentifierDeclarationKind.LABEL
            isParameter(element) -> IdentifierDeclarationKind.PARAMETER
            isLocalVariable(element) -> IdentifierDeclarationKind.LOCAL_VARIABLE
            isBindableFunctionDeclarationName(element) -> IdentifierDeclarationKind.FUNCTION
            else -> null
        }

    fun isFunctionDefinition(element: LuaIdentifier): Boolean =
        element.parent is LuaFunctionDefinition

    fun isFunctionDeclarationName(element: LuaIdentifier): Boolean {
        val parent = element.parent
        if (parent is LuaFunctionName) {
            val names = PsiTreeUtil.findChildrenOfType(parent, LuaIdentifier::class.java)
            return names.lastOrNull() == element
        }

        return isLocalFunctionDeclarationName(element)
    }

    /**
     * Any name component of a qualified declaration (`function net.ping()`):
     * non-final components extend tables, so they are assignment-target-like
     * and must not be classified as unresolved variables.
     */
    fun isFunctionDeclarationPathComponent(element: LuaIdentifier): Boolean =
        element.parent is LuaFunctionName

    fun isBindableFunctionDeclarationName(element: LuaIdentifier): Boolean {
        val parent = element.parent
        if (parent is LuaFunctionName) {
            val names = PsiTreeUtil.findChildrenOfType(parent, LuaIdentifier::class.java)
            return names.singleOrNull() == element
        }

        return isLocalFunctionDeclarationName(element)
    }

    /** Whether [statement] declares a function, `function f() end` or `local function f() end`. */
    fun isFunctionDeclarationStatement(statement: LuaStatement): Boolean {
        val first = LuaPsiVisibleLeaves.firstWithin(statement) ?: return false
        return first.text == "function" || isLocalFunctionDeclaration(statement)
    }

    /** Whether [statement] reads `local function`, the declaration whose name the body's
     *  own scope binds first. */
    fun isLocalFunctionDeclaration(statement: LuaStatement): Boolean {
        val first = LuaPsiVisibleLeaves.firstWithin(statement) ?: return false
        val second = LuaPsiVisibleLeaves.nextWithin(first, statement) ?: return false
        return first.text == "local" && second.text == "function"
    }

    /** Whether [statement] opens a `for` loop, whose names the loop body alone sees. */
    fun isForStatement(statement: LuaStatement): Boolean =
        LuaPsiVisibleLeaves.firstWithin(statement)?.text == "for"

    private fun isLocalFunctionDeclarationName(element: LuaIdentifier): Boolean {
        val statement = PsiTreeUtil.getParentOfType(element, LuaStatement::class.java) ?: return false
        val declarationTokens = localFunctionDeclarationTokens(statement) ?: return false
        val functionKeyword = declarationTokens.functionKeyword
        if (LuaPsiVisibleLeaves.previousWithin(element, statement) != functionKeyword) return false
        return LuaPsiVisibleLeaves.nextWithin(element, statement)?.text == "("
    }

    fun isFunctionCall(element: LuaIdentifier): Boolean =
        element.parent is LuaFunctionCall

    fun isLocalVariable(element: LuaIdentifier): Boolean {
        if (isLocalAttributeName(element)) return false
        if (isForLoopVariable(element)) return true

        val statement = PsiTreeUtil.getParentOfType(element, LuaStatement::class.java) ?: return false
        val firstToken = LuaPsiVisibleLeaves.firstWithin(statement) ?: return false
        if (firstToken.text != "local") return false

        val secondToken = LuaPsiVisibleLeaves.nextWithin(firstToken, statement) ?: return false
        if (secondToken.text == "function") return false

        for (token in visibleLeafSequence(statement, firstToken)) {
            if (token == element) return true
            if (token.text == "=") return false
        }
        return false
    }

    fun isLocalAttributeName(element: LuaIdentifier): Boolean {
        val attributeNameList = PsiTreeUtil.getParentOfType(element, LuaAttributeNameList::class.java)
            ?: return false
        if (element.parent != attributeNameList) {
            return true
        }
        return LuaPsiVisibleLeaves.previousWithin(element, attributeNameList)?.text == "<" &&
            LuaPsiVisibleLeaves.nextWithin(element, attributeNameList)?.text == ">"
    }

    fun isForLoopVariable(element: LuaIdentifier): Boolean {
        val context = forLoopContext(element) ?: return false
        if (element.textOffset >= context.loopBody.textRange.startOffset) return false

        for (token in previousVisibleLeavesWithin(element, context.statement)) {
            when (token.text) {
                "for" -> return true
                "in", "=" -> return false
            }
        }
        return false
    }

    fun declarationScope(element: LuaIdentifier): PsiElement? {
        if (isParameter(element)) {
            val functionDefinition = PsiTreeUtil.getParentOfType(element, LuaFunctionDefinition::class.java) ?: return null
            return PsiTreeUtil.findChildOfType(functionDefinition, LuaFunctionBody::class.java) ?: functionDefinition
        }
        if (isForLoopVariable(element)) {
            return forLoopContext(element)?.loopBody
        }
        return PsiTreeUtil.getParentOfType(element, LuaBlock::class.java, LuaChunk::class.java)
    }

    /** Whether [element] is the bare name a `var` rule assigns: `x` in `x = 1`, not the `x` of
     *  `t.x = 1` and not the receiver of a call. */
    fun isAssignmentTarget(element: LuaIdentifier): Boolean {
        val variable = element.parent as? LuaVariableDefinition ?: return false
        if (variable.parent !is LuaVariableList) return false
        return LuaPsiVisibleLeaves.firstWithin(variable) == element &&
            LuaPsiVisibleLeaves.nextWithin(element, variable) == null
    }

    fun isParameter(element: LuaIdentifier): Boolean {
        return generateSequence(element.parent) { it.parent }
            .takeWhile { it !is LuaFunctionDefinition && it !is LuaChunk }
            .any { it is LuaParameterList }
    }

    fun isLabel(element: LuaIdentifier): Boolean {
        val prevLeaf = PsiTreeUtil.prevVisibleLeaf(element)
        val nextLeaf = PsiTreeUtil.nextVisibleLeaf(element)
        return prevLeaf?.text == "::" && nextLeaf?.text == "::"
    }

    fun isGotoLabelReference(element: LuaIdentifier): Boolean {
        val prevLeaf = PsiTreeUtil.prevVisibleLeaf(element)
        return prevLeaf?.text == "goto"
    }

    /** Whether [element] names a field in a table constructor (`name = value`), where the name
     *  is the direct key of a `field` rule, not an assignment inside a function in the table. */
    fun isTableKey(element: LuaIdentifier): Boolean {
        val field = element.parent ?: return false
        if (field.parent !is LuaFieldList) return false
        return LuaPsiVisibleLeaves.firstWithin(field) == element &&
            LuaPsiVisibleLeaves.nextWithin(element, field)?.text == "="
    }

    fun isTableFieldAccess(element: LuaIdentifier): Boolean =
        PsiTreeUtil.prevVisibleLeaf(element)?.text == "."

    /** Whether [element] is the name on the right of a `.` or `:`: every such name belongs to the
     *  member access or the qualified declaration, never to the lexical scope. */
    fun isMemberName(element: LuaIdentifier): Boolean =
        PsiTreeUtil.prevVisibleLeaf(element)?.text.let { it == "." || it == ":" }

    fun isUnresolvedVariableCandidate(element: LuaIdentifier): Boolean =
        unresolvedVariableExclusions.none { check -> check(element) }

    fun isDeclaration(element: LuaIdentifier): Boolean =
        when (declarationKind(element)) {
            null, IdentifierDeclarationKind.LABEL -> false
            else -> true
        }

    private fun forLoopContext(element: LuaIdentifier): ForLoopContext? {
        val statement = PsiTreeUtil.getParentOfType(element, LuaStatement::class.java) ?: return null
        if (!isForStatement(statement)) return null
        val loopBody = PsiTreeUtil.getChildOfType(statement, LuaBlock::class.java) ?: return null
        return ForLoopContext(statement = statement, loopBody = loopBody)
    }

    private fun localFunctionDeclarationTokens(statement: LuaStatement): LocalFunctionDeclarationTokens? {
        val firstToken = LuaPsiVisibleLeaves.firstWithin(statement) ?: return null
        val secondToken = LuaPsiVisibleLeaves.nextWithin(firstToken, statement) ?: return null
        return LocalFunctionDeclarationTokens(firstToken, secondToken)
            .takeIf { isLocalFunctionDeclaration(statement) }
    }

    private fun visibleLeafSequence(scope: PsiElement, start: PsiElement?): Sequence<PsiElement> {
        if (start == null) {
            return emptySequence()
        }
        return generateSequence(start) { current -> LuaPsiVisibleLeaves.nextWithin(current, scope) }
    }

    private fun previousVisibleLeavesWithin(
        start: PsiElement,
        scope: PsiElement
    ): Sequence<PsiElement> = generateSequence(PsiTreeUtil.prevVisibleLeaf(start)) { current ->
        PsiTreeUtil.prevVisibleLeaf(current)
    }.takeWhile { token ->
        PsiTreeUtil.isAncestor(scope, token, false)
    }
}
