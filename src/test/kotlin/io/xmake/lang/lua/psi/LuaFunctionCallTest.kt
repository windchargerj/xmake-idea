package io.xmake.lang.lua.psi

import com.intellij.psi.PsiErrorElement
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

    fun testTableArgumentKeepsItsFieldsEvenWhenTheyCallOtherFunctions() {
        for (table in listOf("{value=1}", "{g(x)}", "{key = g(x, y), h(z)}")) {
            for (source in listOf("f$table", "f($table)")) {
                val outer = outerCall(source)
                assertEquals(source, listOf(table), outer.arguments.map { it.text })
            }
        }
    }

    fun testIndexAndParenthesizedReceiverKeepTheirCallsSeparate() {
        for (source in listOf("f[g(x)](y)", "(g(x))(y)")) {
            val outer = outerCall(source)
            assertNull(source, outer.calledFunction)
            assertEquals(source, listOf("y"), outer.arguments.map { it.text })
        }
    }

    fun testMethodAfterAnIndexOwnsItsArguments() {
        val outer = outerCall("handlers[key(x)]:run(y, z)")
        assertEquals("run", outer.calleeName)
        assertEquals(listOf("y", "z"), outer.arguments.map { it.text })
    }

    fun testEachInvocationInAChainKeepsItsOwnNameAndArguments() {
        val chain = outerCall("a:b(g(x)):c{h(y)}('z').finish 'done'")
        assertEquals("b", chain.calleeName)
        assertEquals(listOf("g(x)"), chain.arguments.map { it.text })
        assertEquals(
            listOf("b", "c", null, "finish"),
            chain.argumentLists.map { it.calledFunction?.name },
        )
        assertEquals(
            listOf("g(x)", "{h(y)}", "'z'", "'done'"),
            chain.argumentLists.map { it.arguments.single().text },
        )
    }

    private fun outerCall(source: String): LuaFunctionCall {
        val file = configureXMakeLua(source)
        assertNull(source, PsiTreeUtil.findChildOfType(file, PsiErrorElement::class.java))
        return PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single { it.text == source }
    }

    private fun call(): LuaFunctionCall =
        PsiTreeUtil.findChildrenOfType(myFixture.file, LuaFunctionCall::class.java).single()
}
