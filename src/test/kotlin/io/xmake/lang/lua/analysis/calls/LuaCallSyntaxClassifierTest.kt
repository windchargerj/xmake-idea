package io.xmake.lang.lua.analysis.calls

import io.xmake.lang.XMakeTestCase

class LuaCallSyntaxClassifierTest : XMakeTestCase() {
    private fun syntax(source: String) = LuaCallSyntaxAnalyzer.classify(identifierAtCaret(source))

    fun testAPlainCallDoesNotDependOnWhereItsNameWasDeclared() {
        for (source in listOf(
            """pri<caret>nt("hello")""",
            """add_ru<caret>les("mode.debug")""",
            "local function greet(name) return name end\ngre<caret>et('codex')",
            "local mod = {}\nfunction mod.foo() end\nfo<caret>o()",
        )) {
            assertEquals(source, LuaCallSyntax.PlainCall, syntax(source))
        }
    }

    fun testDottedNamesAndMethodReceiversKeepTheirOwnSeparator() {
        val call = syntax("""local joined = foo.bar.ge<caret>t("key")""") as LuaCallSyntax.MemberCall
        assertEquals(".", call.separator)
        assertEquals("foo.bar", call.receiver?.path)
        assertEquals("foo", call.receiver?.root?.name)

        val method = syntax("""target:a<caret>dd("defines", "DEBUG")""") as LuaCallSyntax.MemberCall
        assertEquals(":", method.separator)
        assertEquals("target", method.receiver?.path)
    }

    fun testCommentsDoNotInterruptTheReceiverOrItsArguments() {
        val call = syntax("""
            foo -- before dot
              . bar -- before method
              : ru<caret>n -- before arguments
              ("x")
        """.trimIndent()) as LuaCallSyntax.MemberCall
        assertEquals("foo.bar", call.receiver?.path)
        assertEquals(":", call.separator)
    }

    fun testAnIndexDoesNotExposeTheTableOrIndexAsTheReceiver() {
        for (expression in listOf("table.keys[index.key]", "m[index]", "m[index].child", "(m)")) {
            val call = syntax("""local value = $expression.valu<caret>e("x")""") as LuaCallSyntax.MemberCall
            assertEquals(expression, ".", call.separator)
            assertNull(expression, call.receiver)
        }
    }

    fun testEachArgumentGroupNamesItsOwnCall() = code {
        """source.read "data":map{g(x)}.finish()"""
    }.editor {
        fun role(name: String) = LuaCallSyntaxAnalyzer.classify(identifiers(name).single())
        assertEquals("source", (role("read") as LuaCallSyntax.MemberCall).receiver?.path)
        assertEquals(LuaCallSyntax.MemberCall(":", null), role("map"))
        assertEquals(LuaCallSyntax.PlainCall, role("g"))
        assertEquals(LuaCallSyntax.None, role("x"))
        assertEquals(LuaCallSyntax.MemberCall(".", null), role("finish"))
    }

    fun testATableArgumentCannotBecomePartOfTheReceiver() {
        for (separator in listOf(".", ":")) {
            code { """local value = first.call({ key = 1 })${separator}second("x")""" }.editor {
                fun role(name: String) = LuaCallSyntaxAnalyzer.classify(identifiers(name).single())
                assertEquals(LuaCallSyntax.ReceiverRoot, role("first"))
                val call = role("call") as LuaCallSyntax.MemberCall
                assertEquals(".", call.separator)
                assertEquals("first", call.receiver?.path)
                assertEquals(LuaCallSyntax.None, role("key"))
                assertEquals(LuaCallSyntax.MemberCall(separator, null), role("second"))
            }
        }
    }

    fun testAPlainCallRemainsACallWhenItsResultIsUsed() {
        assertEquals(LuaCallSyntax.PlainCall, syntax("mak<caret>e().run()"))
        assertEquals(LuaCallSyntax.MemberCall(".", null), syntax("make().ru<caret>n()"))
    }

    fun testAFieldReadIsNotACall() {
        assertEquals(LuaCallSyntax.None, syntax("local ref = m.ru<caret>n"))
    }
}
