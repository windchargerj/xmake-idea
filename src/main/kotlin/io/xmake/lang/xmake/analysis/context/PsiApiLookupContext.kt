package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement

/**
 * The API lookup view at an element; for a call identifier, at the statement that opens the
 * structural entry it names, else at the identifier itself.
 */
internal object PsiApiLookupContext {

    fun at(element: PsiElement): ApiLookupView =
        ApiLookupView.fromState(PsiDomainContextQuery.stateAt(element))

    fun forIdentifier(identifier: LuaIdentifier): ApiLookupView =
        structuralEntryParentContext(identifier) ?: at(identifier)

    private fun structuralEntryParentContext(identifier: LuaIdentifier): ApiLookupView? {
        val name = identifier.name
        if (!LuaIdentifierRoles.isFunctionCall(identifier)) {
            return null
        }

        val statement = PsiTreeUtil.getParentOfType(identifier, LuaStatement::class.java) ?: return null
        val statementStart = statement.textRange.startOffset

        val regions = PsiDomainContextQuery.regions(identifier.containingFile)

        return LookupContext.forStructuralEntry(
            entryName = name,
            statementStart = statementStart,
            identifierOffset = identifier.textOffset,
            regions = regions,
            scopeKinds = projectScopeKinds(identifier.project),
        )
    }
}
