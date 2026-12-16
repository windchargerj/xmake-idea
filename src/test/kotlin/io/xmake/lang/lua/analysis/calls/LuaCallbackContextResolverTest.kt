package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.parseXMakeLua

/** A parameter of a callback has a position; the name Lua 5.5 gives its vararg has none. */
class LuaCallbackContextResolverTest : XMakeTestCase() {

    fun testEachNamedParameterHasItsPosition() {
        val file = parseXMakeLua("on_load(function(target, options, ...rest) return rest end)")

        assertEquals(0, LuaCallbackContextResolver.resolveParameterContext(declaration(file, "target"))?.parameterIndex)
        assertEquals(1, LuaCallbackContextResolver.resolveParameterContext(declaration(file, "options"))?.parameterIndex)
        assertNull(LuaCallbackContextResolver.resolveParameterContext(declaration(file, "rest")))
    }

    fun testOnlyDirectCallbacksInheritTheEnclosingCall() {
        val file = parseXMakeLua(
            """
            outer(function(direct)
                local nested = function(inner) end
            end, { hook = function(field) end }, wrap(function(wrapped) end), (function(grouped) end))
            """.trimIndent()
        )
        fun context(name: String): LuaCallbackCallContext? {
            val parameter = requireNotNull(LuaCallbackContextResolver.resolveParameterContext(declaration(file, name)))
            return LuaCallbackContextResolver.resolveCallContext(parameter.functionBody)
        }

        assertEquals("outer", context("direct")?.calleeName)
        assertNull(context("inner"))
        assertNull(context("field"))
        assertEquals("wrap", context("wrapped")?.calleeName)
        assertEquals("outer", context("grouped")?.calleeName)
    }

    fun testCallbackBelongsToTheInvocationReceivingIt() {
        val file = parseXMakeLua(
            "source(function(first) end):map(function(second) end)(function(third) end)",
        )
        fun callee(name: String): String? {
            val parameter = requireNotNull(LuaCallbackContextResolver.resolveParameterContext(declaration(file, name)))
            return LuaCallbackContextResolver.resolveCallContext(parameter.functionBody)?.calleeName
        }

        assertEquals("source", callee("first"))
        assertEquals("map", callee("second"))
        assertNull(callee("third"))
    }

    private fun declaration(file: PsiFile, name: String): LuaIdentifier =
        PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).first { it.text == name }
}
