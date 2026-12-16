package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier

/**
 * Plugin-local PSI call-chain extraction coverage.
 *
 * These assertions protect the IDE's syntactic decomposition of member-call
 * chains; they are not xmake-specific specification tests.
 */
class LuaCallChainDetectorTest : XMakeTestCase() {

    fun testResolvesModuleCallChain() {
        val identifier = identifierAtCaret(
            """
            local joined = foo.bar.ge<caret>t("key")
            """.trimIndent()
        )

        val chain = requireNotNull(LuaCallChainDetector.resolve(identifier))
        assertEquals(listOf("foo", "bar", "get"), chain.pathSegments)
        assertEquals(listOf(".", "."), chain.separators)
        assertEquals("get", chain.targetIdentifier.text)
    }

    fun testResolvesInstanceMethodChain() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    target:a<caret>dd("defines", "DEBUG")
                end)
            target_end()
            """.trimIndent()
        )

        val chain = requireNotNull(LuaCallChainDetector.resolve(identifier))
        assertEquals(listOf("target", "add"), chain.pathSegments)
        assertEquals(listOf(":"), chain.separators)
        assertEquals("add", chain.targetIdentifier.text)
    }

    fun testReturnsNullForStandaloneFunctionCall() {
        val identifier = identifierAtCaret(
            """
            pri<caret>nt("hello")
            """.trimIndent()
        )

        assertNull(LuaCallChainDetector.resolve(identifier))
    }

    fun testAnIndexBetweenMembersDoesNotJoinTheChain() {
        val identifier = identifierAtCaret(
            """
            local value = table.keys[index.key].valu<caret>e("x")
            """.trimIndent()
        )

        val chain = requireNotNull(LuaCallChainDetector.resolve(identifier))
        assertEquals(listOf("table", "keys", "value"), chain.pathSegments)
        assertEquals(listOf(".", "."), chain.separators)
    }

    fun testStringAndTableArgumentsStayOutOfTheMemberPath() {
        val member = identifierAtCaret("""source.read "data":map{g(x)}.fi<caret>nish()""")
        val chain = requireNotNull(LuaCallChainDetector.resolve(member))
        assertEquals(listOf("source", "read", "map", "finish"), chain.pathSegments)
        assertEquals(listOf(".", ":", "."), chain.separators)
    }

    fun testResolvesTheFinalMemberAfterACall() {
        val identifier = identifierAtCaret(
            """
            local value = first.call({ key = 1 }).sec<caret>ond("x")
            """.trimIndent()
        )

        val chain = requireNotNull(LuaCallChainDetector.resolve(identifier))
        assertEquals(listOf("first", "call", "second"), chain.pathSegments)
        assertEquals(listOf(".", "."), chain.separators)
        assertEquals("second", chain.targetIdentifier.text)
    }

    /** `first.call({ key = 1 })<separator>second("x")`: the parentheses and the braces of the
     *  call after `first` keep what they enclose from standing between `call` and `second`. */
    private fun assertTheCallBetweenTwoMembersStaysOutsideTheirSeparator(text: String, separator: String) {
        val file = configureXMakeLua(text)
        val outer = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).last { it.text.startsWith("first.") }
        val identifiers = PsiTreeUtil.findChildrenOfType(outer, LuaIdentifier::class.java).sortedBy { it.textOffset }
        val (first, call, key, second) = identifiers

        assertEquals(".", LuaCallChainDetector.directMemberSeparator(first, call, outer))
        assertEquals(separator, LuaCallChainDetector.directMemberSeparator(call, second, outer))
        assertNull(LuaCallChainDetector.directMemberSeparator(first, second, outer))
        assertNull(LuaCallChainDetector.directMemberSeparator(call, key, outer))
        assertNull(LuaCallChainDetector.directMemberSeparator(key, second, outer))
    }

    fun testACallBetweenTwoMembersStaysOutsideTheirSeparator() {
        assertTheCallBetweenTwoMembersStaysOutsideTheirSeparator(
            """local value = first.call({ key = 1 }).second("x")""",
            ".",
        )
    }

    fun testACallBetweenAReceiverAndItsMethodStaysOutsideTheirSeparator() {
        assertTheCallBetweenTwoMembersStaysOutsideTheirSeparator(
            """local value = first.call({ key = 1 }):second("x")""",
            ":",
        )
    }

}
