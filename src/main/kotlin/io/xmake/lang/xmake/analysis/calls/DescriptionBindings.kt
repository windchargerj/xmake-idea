package io.xmake.lang.xmake.analysis.calls

import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier

/** One file's observed calls. A site can reach both a Lua value and a builtin on different visits. */
internal data class DescriptionBindings(
    val builtins: Set<LuaFunctionCall> = emptySet(),
    val shadowed: Set<LuaFunctionCall> = emptySet(),
    val callers: Map<LuaFunctionBody, Set<LuaFunctionCall>> = emptyMap(),
    val namedCallbacks: Map<LuaFunctionCall, LuaIdentifier> = emptyMap(),
) {
    fun isMixed(call: LuaFunctionCall): Boolean = call in builtins && call in shadowed

    fun isShadowed(call: LuaFunctionCall): Boolean = when (call) {
        in builtins -> false
        in shadowed -> true
        // Unvisited branches, independent files and editor copies still have file-local evidence.
        else -> call.calledFunction?.let { LuaNameVisibility.resolveBinding(it) } != null
    }

    fun canBeBuiltin(call: LuaFunctionCall): Boolean =
        call in builtins || (!isShadowed(call) && call.isXMakeCallCandidate())

    fun isUnshadowedCandidate(call: LuaFunctionCall): Boolean =
        call !in shadowed && canBeBuiltin(call)

    companion object {
        val EMPTY = DescriptionBindings()

        fun merge(visits: List<DescriptionBindings>): DescriptionBindings {
            if (visits.size <= 1) return visits.firstOrNull() ?: EMPTY
            val builtins = mutableSetOf<LuaFunctionCall>()
            val shadowed = mutableSetOf<LuaFunctionCall>()
            val callers = mutableMapOf<LuaFunctionBody, MutableSet<LuaFunctionCall>>()
            val callbacks = mutableMapOf<LuaFunctionCall, LuaIdentifier>()
            for ((builtinCalls, luaCalls, functionCalls, namedCallbacks) in visits) {
                callbacks += namedCallbacks
                builtins += builtinCalls
                shadowed += luaCalls
                for ((body, calls) in functionCalls) callers.getOrPut(body) { mutableSetOf() } += calls
            }
            return DescriptionBindings(builtins, shadowed, callers, callbacks)
        }
    }
}
