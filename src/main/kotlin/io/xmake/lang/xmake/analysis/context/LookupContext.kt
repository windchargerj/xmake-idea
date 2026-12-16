package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.analysis.lookup.asLookupScope
import io.xmake.lang.xmake.analysis.lookup.projectScopeKinds
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

/** Selects the [ApiLookupView] for a position or a name being resolved. */
object LookupContext {

    internal fun at(element: PsiElement): ApiLookupView =
        ApiLookupView.fromState(element.domainState())

    internal fun at(file: PsiFile, offset: Int): ApiLookupView =
        ApiLookupView.fromState(file.domainStateAt(offset))

    /** In `target("core")`, resolve `target` in the parent even though its range includes the call. */
    internal fun forIdentifier(identifier: LuaIdentifier): ApiLookupView =
        identifier.withScopeSnapshot { file, snapshot ->
            val scopes = snapshot.fileScope
            fun atPosition() = ApiLookupView.fromState(scopes.stateAt(identifier.textRange.startOffset))

            if (!LuaIdentifierRoles.isFunctionCall(identifier)) return@withScopeSnapshot atPosition()
            val statement = PsiTreeUtil.getParentOfType(identifier, LuaStatement::class.java)
                ?: return@withScopeSnapshot atPosition()
            forStructuralEntry(
                entryName = identifier.name,
                statementStart = statement.textRange.startOffset,
                identifierOffset = identifier.textOffset,
                regions = scopes.regions,
                scopeKinds = projectScopeKinds(file.project),
            ) ?: atPosition()
        }

    /** Returns the parent view only if this statement opened a matching configuration or namespace. */
    fun forStructuralEntry(
        entryName: String,
        statementStart: Int,
        identifierOffset: Int,
        regions: List<DomainRegion>,
        scopeKinds: Collection<String> = emptyList(),
    ): ApiLookupView? {
        val entry = DescriptionScopeCallClassifier.classify(entryName, scopeKinds)
        if (entry !is DescriptionScopeCall.ConfigurationEntry && entry != DescriptionScopeCall.NamespaceEntry) {
            return null
        }

        fun DomainRegion.openedHere(): Boolean {
            if (rangeStartOffset != statementStart) return false
            return when (entry) {
                is DescriptionScopeCall.ConfigurationEntry ->
                    domain == DomainKind.CONFIGURATION && configurationType == entry.type
                DescriptionScopeCall.NamespaceEntry ->
                    domain == DomainKind.DESCRIPTION && root is DomainRoot.Namespace
            }
        }

        val enclosing = DomainRegionSelection.regionsAt(regions, identifierOffset, regions.fileEndOffset())
        if (enclosing.none { it.openedHere() }) return null

        val parent = enclosing.firstOrNull { !it.openedHere() } ?: return ApiLookupView.DESCRIPTION_GLOBAL_ROOT
        return parent.asLookupScope()
    }
}
