package io.xmake.lang.xmake.analysis.calls

import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier

/** Independent observations at one PSI call. The callback name is the argument at this
 *  site, even if successive invocations capture different function values. */
@ConsistentCopyVisibility
internal data class CallBindings private constructor(
    val lua: Boolean = false,
    val builtin: Boolean = false,
    val keepsScope: Boolean = false,
    val closesScope: Boolean = false,
    val namedCallback: LuaIdentifier? = null,
) {
    fun merge(other: CallBindings): CallBindings =
        if (this == other) this else CallBindings(
            lua = lua || other.lua,
            builtin = builtin || other.builtin,
            keepsScope = keepsScope || other.keepsScope,
            closesScope = closesScope || other.closesScope,
            namedCallback = namedCallback ?: other.namedCallback,
        )

    companion object {
        val LUA = CallBindings(lua = true)
        val BUILTIN = CallBindings(builtin = true)
        val PERSISTENT = CallBindings(builtin = true, keepsScope = true)
        val DICTIONARY = CallBindings(builtin = true, closesScope = true)
        val UNCERTAIN = CallBindings(builtin = true, keepsScope = true, closesScope = true)
        fun withCallback(name: LuaIdentifier) = CallBindings(builtin = true, closesScope = true, namedCallback = name)
    }
}

/** Call sites belong to the invoking file. Reverse edges belong to the function's defining file. */
internal data class DescriptionBindings(
    val calls: Map<LuaFunctionCall, CallBindings> = emptyMap(),
    val callers: Map<LuaFunctionBody, Set<LuaFunctionCall>> = emptyMap(),
) {
    /** Unvisited branches, independent files and editor copies still have file-local evidence. */
    operator fun get(call: LuaFunctionCall): CallBindings = calls[call] ?: when {
        !call.isXMakeCallCandidate() -> CallBindings.LUA
        call.calledFunction?.let { LuaNameVisibility.resolveBinding(it) } != null -> CallBindings.LUA
        else -> CallBindings.BUILTIN
    }

    fun isUnshadowedCandidate(call: LuaFunctionCall): Boolean = !get(call).lua

    companion object {
        val EMPTY = DescriptionBindings()

        fun merge(visits: List<DescriptionBindings>): DescriptionBindings {
            if (visits.size <= 1) return visits.firstOrNull() ?: EMPTY
            val calls = mutableMapOf<LuaFunctionCall, CallBindings>()
            val callers = mutableMapOf<LuaFunctionBody, MutableSet<LuaFunctionCall>>()
            for ((observations, sites) in visits) {
                for ((call, binding) in observations) calls.merge(call, binding, CallBindings::merge)
                for ((body, sources) in sites) callers.getOrPut(body) { mutableSetOf() } += sources
            }
            return DescriptionBindings(calls, callers)
        }
    }
}
