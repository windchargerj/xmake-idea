package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

/** Selects the [ApiLookupView] for a position or a name being resolved. */
internal object LookupContext {

    fun at(element: PsiElement): ApiLookupView =
        element.withScopeSnapshot { _, snapshot ->
            snapshot.viewAt(element)
        }

    fun at(file: PsiFile, offset: Int): ApiLookupView =
        file.withScopeSnapshot { _, snapshot ->
            val position = offset.coerceIn(0, file.textLength)
            file.findElementAt(position)?.let { snapshot.argumentView(it) }
                ?: snapshot.fileScope.regionAt(position).lookupView
        }

    /** In `target("core")`, resolve `target` in the parent even though its range includes the call. */
    fun forIdentifier(identifier: LuaIdentifier): ApiLookupView =
        identifier.withScopeSnapshot { file, snapshot ->
            snapshot.argumentView(identifier)?.let { return@withScopeSnapshot it }
            val scopes = snapshot.fileScope
            fun atPosition() = scopes.regionAt(identifier.textRange.startOffset).lookupView

            if (!LuaIdentifierRoles.isFunctionCall(identifier)) return@withScopeSnapshot atPosition()
            val statement = PsiTreeUtil.getParentOfType(identifier, LuaStatement::class.java)
                ?: return@withScopeSnapshot atPosition()
            forStructuralEntry(
                entryName = identifier.name,
                statementStart = statement.textRange.startOffset,
                identifierOffset = identifier.textOffset,
                scopes = scopes,
                scopeKinds = projectScopeKinds(file),
            ) ?: atPosition()
        }

    /** Returns the parent view only if this statement opened a matching configuration or namespace. */
    fun forStructuralEntry(
        entryName: String,
        statementStart: Int,
        identifierOffset: Int,
        scopes: FileScope,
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
                    domain == DomainKind.CONFIGURATION && configurationScopeKind == entry.scopeKind
                DescriptionScopeCall.NamespaceEntry ->
                    domain == DomainKind.DESCRIPTION && root is DomainRoot.Namespace
            }
        }

        val enclosing = scopes.regionsAt(identifierOffset)
        if (enclosing.none { it.openedHere() }) return null

        val parent = enclosing.firstOrNull { !it.openedHere() } ?: return ApiLookupView.DESCRIPTION_GLOBAL_ROOT
        return parent.lookupView
    }
}
