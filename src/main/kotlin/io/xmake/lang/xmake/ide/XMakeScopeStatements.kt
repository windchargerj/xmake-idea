package io.xmake.lang.xmake.ide

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.context.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

private enum class ScopeOpening { INLINE, OPEN }

internal fun LuaStatement.opensScope(): Boolean =
    eligibleCall()?.calleeName?.let { DescriptionScopeCallClassifier.isStructuralEntry(it, project.xmakeApi.projectScopeKinds) } ?: false

internal fun LuaStatement.leavesScopeOpen(): Boolean =
    openingShape() == ScopeOpening.OPEN

internal fun LuaStatement.closesScopeOnItsLine(): Boolean =
    openingShape() == ScopeOpening.INLINE

private fun LuaStatement.openingShape(): ScopeOpening? {
    val call = eligibleCall() ?: return null
    val name = call.calleeName ?: return null
    val closesInline = when (val entry = DescriptionScopeCallClassifier.classify(name, project.xmakeApi.projectScopeKinds)) {
        DescriptionScopeCall.NamespaceEntry ->
            LuaCallArgumentShapes.argumentKind(call, 1) == LuaCallArgumentKind.FUNCTION
        is DescriptionScopeCall.ConfigurationEntry ->
            ConfigurationEntryCallParser.parse(entry, name, call).closesScopeOnReturn
        else -> return null
    }
    return if (closesInline) ScopeOpening.INLINE else ScopeOpening.OPEN
}

/** The statement is the end call of a scope an earlier statement opened: `target_end()`. */
internal fun LuaStatement.endsScope(): Boolean =
    eligibleCall()?.calleeName?.let { DescriptionScopeCallClassifier.isStructuralEnd(it, project.xmakeApi.projectScopeKinds) } ?: false

/** The statement makes a call that opens or closes a scope, `target("demo")` or `target_end()`. */
internal fun LuaStatement.isStructuralCall(): Boolean =
    eligibleCall()?.calleeName?.let { DescriptionScopeCallClassifier.isStructural(it, project.xmakeApi.projectScopeKinds) } ?: false

private fun LuaStatement.eligibleCall(): LuaFunctionCall? =
    call?.takeIf { it.isXMakeCallCandidate() }
