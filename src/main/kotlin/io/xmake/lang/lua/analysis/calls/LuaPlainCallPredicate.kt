package io.xmake.lang.lua.analysis.calls

import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier

internal object LuaPlainCallPredicate {

    @RequiresReadLock
    fun isPlainUnshadowedNameCall(call: LuaFunctionCall, callee: LuaIdentifier): Boolean {
        val observation = LuaPlainCallObserver.observe(call)
        return observation is LuaPlainCallObservation.PlainUnshadowed &&
            call.calledFunction === callee &&
            observation.name == callee.name
    }

    @RequiresReadLock
    fun isProvenNonPlainOrShadowed(call: LuaFunctionCall): Boolean =
        LuaPlainCallObserver.observe(call) === LuaPlainCallObservation.ProvenNonPlainOrShadowed
}
