package io.xmake.lang.xmake.analysis.calls

import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier

internal enum class ScopeOnReturn { KEEP_OPEN, CLOSE }

/** Each execution picks one target. At an editor position, several executions can reach
 *  different Lua declarations or alternate between Lua and the builtin. */
@ConsistentCopyVisibility
internal data class CallBindings private constructor(
    val luaDeclarations: Set<LuaIdentifier> = emptySet(),
    val mayCallBuiltin: Boolean,
    /** Only named body arguments need execution evidence. Literal bodies use their syntax. */
    val namedBodyReturns: Set<ScopeOnReturn> = emptySet(),
    val namedCallback: LuaIdentifier? = null,
) {
    val mayCallLua: Boolean get() = luaDeclarations.isNotEmpty()
    val isAmbiguous: Boolean get() = luaDeclarations.size > 1 || (mayCallBuiltin && mayCallLua)

    fun merge(other: CallBindings): CallBindings =
        if (this == other) this else CallBindings(
            luaDeclarations = luaDeclarations + other.luaDeclarations,
            mayCallBuiltin = mayCallBuiltin || other.mayCallBuiltin,
            namedBodyReturns = namedBodyReturns + other.namedBodyReturns,
            namedCallback = namedCallback ?: other.namedCallback,
        )

    companion object {
        fun lua(declaration: LuaIdentifier) = CallBindings(setOf(declaration), mayCallBuiltin = false)

        val BUILTIN = CallBindings(mayCallBuiltin = true)
        val KEEPS_SCOPE = BUILTIN.copy(namedBodyReturns = setOf(ScopeOnReturn.KEEP_OPEN))
        val CLOSES_SCOPE = BUILTIN.copy(namedBodyReturns = setOf(ScopeOnReturn.CLOSE))
        val UNKNOWN_NAMED_BODY = BUILTIN.copy(namedBodyReturns = ScopeOnReturn.entries.toSet())

        fun withCallback(name: LuaIdentifier) = CLOSES_SCOPE.copy(namedCallback = name)
    }
}

/** Call sites belong to the invoking file. Reverse edges belong to the function's defining file. */
internal data class DescriptionBindings(
    val calls: Map<LuaFunctionCall, CallBindings> = emptyMap(),
    val callers: Map<LuaFunctionBody, Set<LuaFunctionCall>> = emptyMap(),
) {
    fun builtinCandidate(call: LuaFunctionCall): CallBindings? {
        val observed = calls[call]
        if (observed != null) return observed.takeIf { it.mayCallBuiltin }

        // Unvisited branches, independent files and editor copies have only file-local evidence.
        if (!call.isXMakeCallCandidate()) return null
        if (call.calledFunction?.let { LuaNameVisibility.resolveBinding(it) } != null) return null
        return CallBindings.BUILTIN
    }

    fun isUnshadowedCandidate(call: LuaFunctionCall): Boolean {
        val candidate = builtinCandidate(call) ?: return false
        return !candidate.mayCallLua
    }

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
