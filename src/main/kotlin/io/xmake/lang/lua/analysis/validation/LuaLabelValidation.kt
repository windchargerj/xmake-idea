package io.xmake.lang.lua.analysis.validation

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.psi.IdentifierDeclarationKind
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement

internal object LuaLabelValidation {

    fun validate(element: LuaIdentifier): IdentifierValidationIssue? =
        when {
            LuaIdentifierRoles.isGotoLabelReference(element) -> validateGotoLabelReference(element)
            LuaIdentifierRoles.isLabel(element) -> validateLabelDeclaration(element)
            else -> null
        }

    private fun validateGotoLabelReference(element: LuaIdentifier): IdentifierValidationIssue? {
        val name = element.name
        val label = LuaLabelVisibility.resolveLabelReference(element)
            ?: return IdentifierValidationIssue(
                message = "Label '$name' is not visible in this block or function",
                availableScopes = emptyList(),
                severity = IdentifierValidationSeverity.ERROR,
                errorElement = element
            )

        val blockedBy = findLocalScopeBarrier(element, label)
        if (blockedBy != null) {
            return IdentifierValidationIssue(
                message = "goto '$name' jumps into the domain of local '${blockedBy.name}'",
                availableScopes = emptyList(),
                severity = IdentifierValidationSeverity.ERROR,
                errorElement = element
            )
        }

        return null
    }

    private fun validateLabelDeclaration(element: LuaIdentifier): IdentifierValidationIssue? {
        val name = element.name
        val conflict = findVisibleLabelConflict(element) ?: return null
        return IdentifierValidationIssue(
            message = "Label '$name' conflicts with visible label '${conflict.name}'",
            availableScopes = emptyList(),
            severity = IdentifierValidationSeverity.ERROR,
            errorElement = element
        )
    }

    private fun findLocalScopeBarrier(
        gotoReference: LuaIdentifier,
        label: LuaIdentifier
    ): LuaIdentifier? {
        val root = LuaLabelVisibility.labelVisibilityRoot(gotoReference) ?: return null
        val labelAnchor = statementAnchor(label)
        val gotoAnchor = statementAnchor(gotoReference)

        return PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java)
            .asSequence()
            .filter { it !== gotoReference && it !== label }
            .filter {
                val kind = LuaIdentifierRoles.declarationKind(it)
                kind == IdentifierDeclarationKind.LOCAL_VARIABLE || kind == IdentifierDeclarationKind.FUNCTION
            }
            .filter { declarationEnclosesLabel(it, labelAnchor) }
            .filter { gotoAnchor.textRange.startOffset < declarationVisibilityStartOffset(it) }
            .filter { labelAnchor.textRange.startOffset >= declarationVisibilityStartOffset(it) }
            .sortedBy { it.textOffset }
            .firstOrNull()
    }

    private fun declarationEnclosesLabel(declaration: LuaIdentifier, labelAnchor: PsiElement): Boolean {
        val scope = LuaIdentifierRoles.declarationScope(declaration) ?: return false
        return PsiTreeUtil.isAncestor(scope, labelAnchor, false)
    }

    private fun declarationVisibilityStartOffset(declaration: LuaIdentifier): Int {
        if (LuaIdentifierRoles.isForLoopVariable(declaration) || LuaIdentifierRoles.isParameter(declaration)) {
            return (LuaIdentifierRoles.declarationScope(declaration) ?: declaration).textRange.startOffset
        }

        val scope = LuaIdentifierRoles.declarationScope(declaration) ?: return declaration.textRange.startOffset
        val declarationStatement = PsiTreeUtil.getParentOfType(declaration, LuaStatement::class.java)
            ?: return scope.textRange.startOffset
        val nextStatement = PsiTreeUtil.getNextSiblingOfType(declarationStatement, LuaStatement::class.java)

        return nextStatement?.textRange?.startOffset ?: scope.textRange.endOffset
    }

    private fun findVisibleLabelConflict(element: LuaIdentifier): LuaIdentifier? {
        val name = element.name
        var currentScope = true

        for (scope in LuaLabelVisibility.labelScopeChain(element)) {
            ProgressManager.checkCanceled()
            val candidates = LuaLabelVisibility.labelsDeclaredInScope(scope, name)
                .filter { it !== element }
                .sortedBy { it.textOffset }

            val conflict = if (currentScope) {
                candidates.firstOrNull { it.textOffset < element.textOffset }
            } else {
                candidates.firstOrNull()
            }
            if (conflict != null) {
                return conflict
            }
            currentScope = false
        }

        return null
    }

    private fun statementAnchor(element: LuaIdentifier): PsiElement =
        PsiTreeUtil.getParentOfType(element, LuaStatement::class.java) ?: element
}
