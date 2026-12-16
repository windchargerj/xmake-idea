package io.xmake.lang.lua.psi

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil

enum class IdentifierDeclarationKind {
    PARAMETER,
    LOCAL_VARIABLE,
    FUNCTION,
    LABEL,
    UNKNOWN
}

object LuaIdentifierRoles {
    /** In `function net.ping()`, only `ping` is a declaration name. Neither name binds in the block. */
    fun declarationKind(element: LuaIdentifier): IdentifierDeclarationKind =
        when {
            isLabel(element) -> IdentifierDeclarationKind.LABEL
            isParameter(element) -> IdentifierDeclarationKind.PARAMETER
            isLocalVariable(element) -> IdentifierDeclarationKind.LOCAL_VARIABLE
            isFunctionDeclarationName(element) -> IdentifierDeclarationKind.FUNCTION
            else -> IdentifierDeclarationKind.UNKNOWN
        }

    fun isDeclarationName(element: LuaIdentifier): Boolean =
        declarationKind(element) != IdentifierDeclarationKind.UNKNOWN

    /** Only declarations available by bare name participate in variable lookup. */
    fun bindingKind(element: LuaIdentifier): IdentifierDeclarationKind? =
        when (val kind = declarationKind(element)) {
            IdentifierDeclarationKind.UNKNOWN, IdentifierDeclarationKind.LABEL -> null
            IdentifierDeclarationKind.FUNCTION -> kind.takeIf { isBindableFunctionDeclarationName(element) }
            else -> kind
        }

    fun isBindingName(element: LuaIdentifier): Boolean = bindingKind(element) != null

    /** Only local functions introduce a name in the lexical scope. */
    fun isLexicalBinding(element: LuaIdentifier): Boolean =
        isBindingName(element) && !isBareFunctionAssignment(element)

    fun hasFunctionDefinitionParent(element: LuaIdentifier): Boolean =
        element.parent is LuaFunctionDefinition

    fun isFunctionDeclarationName(element: LuaIdentifier): Boolean {
        val path = element.parent as? LuaFunctionName ?: return isLocalFunctionDeclarationName(element)
        return PsiTreeUtil.findChildrenOfType(path, LuaIdentifier::class.java).lastOrNull() == element
    }

    fun isFunctionDeclarationPathComponent(element: LuaIdentifier): Boolean =
        element.parent is LuaFunctionName

    fun isBindableFunctionDeclarationName(element: LuaIdentifier): Boolean =
        if (element.parent is LuaFunctionName) {
            isBareFunctionAssignment(element)
        } else {
            isLocalFunctionDeclarationName(element)
        }

    /** A bare `function f()` assigns to an existing local if one is visible, otherwise to the environment. */
    fun isBareFunctionAssignment(element: LuaIdentifier): Boolean {
        val path = element.parent as? LuaFunctionName ?: return false
        return PsiTreeUtil.findChildrenOfType(path, LuaIdentifier::class.java).singleOrNull() == element
    }

    fun isFunctionDeclarationStatement(statement: LuaStatement): Boolean =
        LuaPsiVisibleLeaves.firstWithin(statement)?.text == "function" || isLocalFunctionDeclaration(statement)

    fun isLocalFunctionDeclaration(statement: LuaStatement): Boolean =
        localFunctionKeyword(statement) != null

    private fun localFunctionKeyword(statement: LuaStatement): PsiElement? {
        val first = LuaPsiVisibleLeaves.firstWithin(statement) ?: return null
        if (first.text != "local") return null
        return LuaPsiVisibleLeaves.nextWithin(first, statement)?.takeIf { it.text == "function" }
    }

    private fun isLocalFunctionDeclarationName(element: LuaIdentifier): Boolean {
        val statement = PsiTreeUtil.getParentOfType(element, LuaStatement::class.java) ?: return false
        val keyword = localFunctionKeyword(statement) ?: return false
        return LuaPsiVisibleLeaves.previousWithin(element, statement) == keyword &&
            LuaPsiVisibleLeaves.nextWithin(element, statement)?.text == "("
    }

    fun isForStatement(statement: LuaStatement): Boolean =
        LuaPsiVisibleLeaves.firstWithin(statement)?.text == "for"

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

        return generateSequence(firstToken) { LuaPsiVisibleLeaves.nextWithin(it, statement) }
            .takeWhile { it.text != "=" }
            .any { it == element }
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

    fun isForLoopVariable(element: LuaIdentifier): Boolean =
        forLoopBodyOfVariable(element) != null

    private fun forLoopBodyOfVariable(element: LuaIdentifier): LuaBlock? {
        val statement = PsiTreeUtil.getParentOfType(element, LuaStatement::class.java) ?: return null
        if (!isForStatement(statement)) return null
        val body = PsiTreeUtil.getChildOfType(statement, LuaBlock::class.java) ?: return null
        if (element.textOffset >= body.textRange.startOffset) return null

        // Only names before `in` (generic for) or `=` (numeric for) bind in the body.
        var token = PsiTreeUtil.prevVisibleLeaf(element)
        while (token != null && PsiTreeUtil.isAncestor(statement, token, false)) {
            when (token.text) {
                "for" -> return body
                "in", "=" -> return null
            }
            token = PsiTreeUtil.prevVisibleLeaf(token)
        }
        return null
    }

    fun declarationScope(element: LuaIdentifier): PsiElement? {
        if (isParameter(element)) {
            val functionDefinition = PsiTreeUtil.getParentOfType(element, LuaFunctionDefinition::class.java) ?: return null
            return PsiTreeUtil.findChildOfType(functionDefinition, LuaFunctionBody::class.java) ?: functionDefinition
        }
        return forLoopBodyOfVariable(element)
            ?: PsiTreeUtil.getParentOfType(element, LuaBlock::class.java, LuaChunk::class.java)
    }

    fun isNameWrite(element: LuaIdentifier): Boolean =
        isAssignmentTarget(element) || isBareFunctionAssignment(element)

    /** Only bare names bind here. In `t.x = 1` neither identifier is an assignment target. */
    fun isAssignmentTarget(element: LuaIdentifier): Boolean {
        val variable = element.parent as? LuaVariableDefinition ?: return false
        if (variable.parent !is LuaVariableList) return false
        return LuaPsiVisibleLeaves.isOnlyWithin(variable, element)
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

    /** Check the direct field so assignments inside nested functions stay assignments. */
    fun isTableKey(element: LuaIdentifier): Boolean {
        val field = element.parent ?: return false
        if (field.parent !is LuaFieldList) return false
        return LuaPsiVisibleLeaves.firstWithin(field) == element &&
            LuaPsiVisibleLeaves.nextWithin(element, field)?.text == "="
    }

    fun isTableFieldAccess(element: LuaIdentifier): Boolean =
        PsiTreeUtil.prevVisibleLeaf(element)?.text == "."

    fun isMemberName(element: LuaIdentifier): Boolean =
        when (PsiTreeUtil.prevVisibleLeaf(element)?.text) {
            ".", ":" -> true
            else -> false
        }

    fun isUnresolvedVariableCandidate(element: LuaIdentifier): Boolean {
        if (hasFunctionDefinitionParent(element) || isFunctionDeclarationPathComponent(element)) return false
        if (isLocalFunctionDeclarationName(element) || isAssignmentTarget(element)) return false
        if (isLocalAttributeName(element) || isLocalVariable(element) || isParameter(element)) return false
        if (isLabel(element) || isGotoLabelReference(element)) return false
        return !isTableKey(element) && !isTableFieldAccess(element) && !isFunctionCall(element)
    }
}
