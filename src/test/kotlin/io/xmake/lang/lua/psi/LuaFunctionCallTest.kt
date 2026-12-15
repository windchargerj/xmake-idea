package io.xmake.lang.lua.psi

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase

class LuaFunctionCallTest : XMakeTestCase() {

    fun testPlainCallNamesItsFunction() {
        configureXMakeLua("""set_kind("binary")""")

        val call = call()
        assertEquals("set_kind", call.calledFunction?.text)
        assertEquals("set_kind", call.calleeName)
    }

    fun testMethodCallInvokesTheMember() {
        configureXMakeLua("""target:fileconfig("a.c")""")

        val call = call()
        assertEquals("fileconfig", call.calledFunction?.text)
        assertEquals("fileconfig", call.calleeName)
    }

    fun testModuleCallInvokesTheField() {
        configureXMakeLua("""io.open("log")""")

        val call = call()
        assertEquals("open", call.calledFunction?.text)
    }

    fun testTableCallNamesItsFunction() {
        configureXMakeLua(
            """
            target { name = "demo" }
            """.trimIndent()
        )

        val call = call()
        assertEquals("target", call.calledFunction?.text)
        assertEquals("target", call.calleeName)
    }

    fun testIdentifierArgumentsAreNotTheCalledFunction() {
        configureXMakeLua("""path.join(name)""")

        val call = call()
        assertEquals("join", call.calledFunction?.text)
    }

    fun testStringCallNamesItsFunction() {
        configureXMakeLua("""includes "extras" """)

        val call = call()
        assertEquals("includes", call.calledFunction?.text)
    }

    private fun call(): LuaFunctionCall =
        PsiTreeUtil.findChildrenOfType(myFixture.file, LuaFunctionCall::class.java).single()
}
