package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier

/** A parameter of a callback has a position; the name Lua 5.5 gives its vararg has none. */
class LuaCallbackContextResolverTest : XMakeTestCase() {

    fun testEachNamedParameterHasItsPosition() {
        val file = configureXMakeLua("on_load(function(target, ...rest) return rest end)")

        assertEquals(0, LuaCallbackContextResolver.resolveParameterContext(declaration(file, "target"))?.parameterIndex)
        assertNull(LuaCallbackContextResolver.resolveParameterContext(declaration(file, "rest")))
    }

    private fun declaration(file: PsiFile, name: String): LuaIdentifier =
        PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).first { it.text == name }
}
