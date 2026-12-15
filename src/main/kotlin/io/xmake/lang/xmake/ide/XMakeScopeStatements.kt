package io.xmake.lang.xmake.ide

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

/** The call a scope-opening statement makes, `target("x")`; null where the statement opens no
 *  scope the parser can see. */
private fun scopeCallOf(statement: LuaStatement): LuaFunctionCall? {
    if (!statement.opensScope()) {
        return null
    }
    return statement.eligibleCall()
}

internal fun LuaStatement.opensScope(): Boolean =
    eligibleCall()?.calleeName?.let { DescriptionScopeCallClassifier.isStructuralEntry(it, project.xmakeApi.projectScopeKinds) } ?: false

/** A scope opens here and does not close on the same line: `option("x", function() end)`
 *  has no body to indent. */
internal fun LuaStatement.leavesScopeOpen(): Boolean =
    scopeCallOf(this)?.let { !LuaCallArgumentShapes.hasFunctionBodyArgument(it) } == true

/** The scope a statement opens closes on its own line, with the function the call runs:
 *  `target("demo", function() end)`. */
internal fun LuaStatement.closesScopeOnItsLine(): Boolean =
    scopeCallOf(this)?.let(LuaCallArgumentShapes::hasFunctionBodyArgument) == true

/** The statement is the end call of a scope an earlier statement opened: `target_end()`. */
internal fun LuaStatement.endsScope(): Boolean =
    eligibleCall()?.calleeName?.let { DescriptionScopeCallClassifier.isStructuralEnd(it, project.xmakeApi.projectScopeKinds) } ?: false

/** The statement makes a call that opens or closes a scope, `target("demo")` or `target_end()`. */
internal fun LuaStatement.isStructuralCall(): Boolean =
    eligibleCall()?.calleeName?.let { DescriptionScopeCallClassifier.isStructural(it, project.xmakeApi.projectScopeKinds) } ?: false

private fun LuaStatement.eligibleCall(): LuaFunctionCall? =
    call?.takeIf { !PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(it) }
