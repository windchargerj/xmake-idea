package io.xmake.lang.xmake.analysis.calls

import io.xmake.lang.lua.analysis.calls.LuaPlainCallPredicate
import io.xmake.lang.lua.psi.LuaFunctionCall

internal object PsiPlainXMakeCallEligibility {

    fun isEligiblePlainXMakeCall(call: LuaFunctionCall, names: Set<String>): Boolean {
        val callee = call.calledFunction ?: return false
        return callee.name in names && isPlainUnshadowedCall(call)
    }

    /** The call names its function directly, and no visible local shadows that name. */
    fun isPlainUnshadowedCall(call: LuaFunctionCall): Boolean =
        call.calledFunction?.let { callee -> LuaPlainCallPredicate.isPlainUnshadowedNameCall(call, callee) } ?: false

    /** The call is provably not a plain unshadowed API call (a member call, a
     *  local shadow); parser-recovery states stay undecided and complete. */
    fun isProvenNonPlainOrShadowedCall(call: LuaFunctionCall): Boolean =
        LuaPlainCallPredicate.isProvenNonPlainOrShadowed(call)
}
