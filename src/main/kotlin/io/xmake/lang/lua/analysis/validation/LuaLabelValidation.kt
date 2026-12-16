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
        val label = LuaLabelVisibility.resolveLabelReference(element)
            ?: return element.labelError("Label '${element.name}' is not visible in this block or function")
        val barrier = findLocalScopeBarrier(element, label) ?: return null
        return element.labelError("goto '${element.name}' jumps into the domain of local '${barrier.name}'")
    }

    private fun validateLabelDeclaration(element: LuaIdentifier): IdentifierValidationIssue? {
        val conflict = findVisibleLabelConflict(element) ?: return null
        return element.labelError("Label '${element.name}' conflicts with visible label '${conflict.name}'")
    }

    private fun LuaIdentifier.labelError(message: String) =
        IdentifierValidationIssue(message = message, availableScopes = emptyList(), errorElement = this)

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
                val kind = LuaIdentifierRoles.bindingKind(it)
                kind == IdentifierDeclarationKind.LOCAL_VARIABLE || kind == IdentifierDeclarationKind.FUNCTION
            }
            .filter { declarationEnclosesLabel(it, labelAnchor) }
            .filter { declaration ->
                val start = declarationVisibilityStartOffset(declaration)
                gotoAnchor.textRange.startOffset < start && start <= labelAnchor.textRange.startOffset
            }
            .minByOrNull { it.textOffset }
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
        for ((depth, scope) in LuaLabelVisibility.labelScopeChain(element).withIndex()) {
            ProgressManager.checkCanceled()
            // In this block only the later duplicate reports a conflict. Outer labels are visible throughout.
            val conflict = LuaLabelVisibility.labelsDeclaredInScope(scope, element.name)
                .filter { it !== element && (depth > 0 || it.textOffset < element.textOffset) }
                .minByOrNull { it.textOffset }
            if (conflict != null) return conflict
        }
        return null
    }

    private fun statementAnchor(element: LuaIdentifier): PsiElement =
        PsiTreeUtil.getParentOfType(element, LuaStatement::class.java) ?: element
}
