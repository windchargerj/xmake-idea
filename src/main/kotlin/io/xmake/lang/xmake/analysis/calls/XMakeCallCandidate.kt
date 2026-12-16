package io.xmake.lang.xmake.analysis.calls

import io.xmake.lang.lua.analysis.calls.LuaGlobalCall
import io.xmake.lang.lua.analysis.calls.classifyGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionCall

/** XMake analysis keeps both direct global calls and uncertain calls during parser recovery. */
internal fun LuaFunctionCall.isXMakeCallCandidate(): Boolean =
    classifyGlobalCall(this) !== LuaGlobalCall.Excluded
