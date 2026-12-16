package io.xmake.lang.xmake.ide

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.scopes.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

/** Only a description region introduces a namespace. Configurations and scripts can inherit it. */
internal val DomainRegion.declaredNamespace: DomainRoot.Namespace?
    get() = if (domain == DomainKind.DESCRIPTION) root as? DomainRoot.Namespace else null

/** The root that owns this entry, or null for regions that do not represent a scope entry. */
internal val DomainRegion.scopeParentRoot: DomainRoot?
    get() = if (domain == DomainKind.CONFIGURATION) root else declaredNamespace?.parent

/** Classify the spelling only. Each editor feature decides which calls it trusts. */
internal fun LuaFunctionCall.scopeCallByName(name: String? = calleeName): DescriptionScopeCall? =
    name?.let { DescriptionScopeCallClassifier.classify(it, projectScopeKinds(this)) }

internal fun LuaFunctionCall.isScopeEntryByName(): Boolean {
    val name = calleeName ?: return false
    return DescriptionScopeCallClassifier.isStructuralEntry(name, projectScopeKinds(this))
}

private enum class ScopeOpening { INLINE, OPEN }

internal fun LuaStatement.opensScope(): Boolean =
    eligibleCall()?.isScopeEntryByName() == true

internal fun LuaStatement.leavesScopeOpen(): Boolean =
    openingShape() == ScopeOpening.OPEN

internal fun LuaStatement.closesScopeOnItsLine(): Boolean =
    openingShape() == ScopeOpening.INLINE

private fun LuaStatement.openingShape(): ScopeOpening? {
    val call = eligibleCall() ?: return null
    val name = call.calleeName ?: return null
    val closesInline = when (val entry = call.scopeCallByName(name)) {
        DescriptionScopeCall.NamespaceEntry ->
            LuaCallArgumentShapes.argumentKind(call, 1) == LuaCallArgumentKind.FUNCTION
        is DescriptionScopeCall.ConfigurationEntry ->
            ConfigurationEntryCallParser.parse(entry, name, call).closesScopeOnReturn
        else -> return null
    }
    return if (closesInline) ScopeOpening.INLINE else ScopeOpening.OPEN
}

/** The statement is the end call of a scope an earlier statement opened: `target_end()`. */
internal fun LuaStatement.endsScope(): Boolean {
    val name = eligibleCall()?.calleeName ?: return false
    return DescriptionScopeCallClassifier.isStructuralEnd(name, projectScopeKinds(this))
}

/** The statement makes a call that opens or closes a scope, `target("demo")` or `target_end()`. */
internal fun LuaStatement.isStructuralCall(): Boolean =
    eligibleCall()?.scopeCallByName() != null

// Indentation retains uncertain calls during parser recovery, including an unfinished body.
private fun LuaStatement.eligibleCall(): LuaFunctionCall? =
    call?.takeIf { it.isXMakeCallCandidate() }
