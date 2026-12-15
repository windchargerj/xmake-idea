package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString

class LuaStaticStringLiteralsTest : XMakeTestCase() {

    fun testRawTextAcceptsDirectAndExpressionWrappedLuaStrings() {
        assertEquals("\"demo\"", LuaStaticStringLiterals.rawText(firstArgument("target(\"demo\")")))
        assertEquals("'demo'", LuaStaticStringLiterals.rawText(firstString("target('demo')")))
    }

    fun testContentTextUnquotesStaticShortStrings() {
        assertEquals("demo", LuaStaticStringLiterals.contentText(firstArgument("target(\"demo\")")))
        assertEquals("demo", LuaStaticStringLiterals.contentText(firstArgument("target('demo')")))
    }

    fun testContentTextDecodesLevelledLongBracketStrings() {
        assertEquals("demo", LuaStaticStringLiterals.contentText(firstArgument("target([[demo]])")))
        assertEquals("demo", LuaStaticStringLiterals.contentText(firstArgument("target([=[demo]=])")))
        assertEquals(
            "line one\nline two",
            LuaStaticStringLiterals.contentText(firstArgument("target([==[\nline one\nline two]==])")),
        )
    }

    fun testContentTextRejectsDynamicAndNestedStringShapes() {
        assertNull(LuaStaticStringLiterals.contentText(firstArgument("target(prefix .. \"demo\")")))
        assertNull(LuaStaticStringLiterals.contentText(firstArgument("target(name)")))
        assertNull(LuaStaticStringLiterals.contentText(firstArgument("target(makeName())")))
        assertNull(LuaStaticStringLiterals.contentText(firstArgument("target({\"demo\"})")))
    }

    fun testExactUnescapedStaticContentPreservesDirectTextWithoutDecoding() {
        assertEquals("demo", LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument("target(\"demo\")")))
        assertEquals("demo", LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument("target('demo')")))
        assertEquals("", LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument("target(\"\")")))
        assertEquals(" ", LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument("target(' ')")))
        assertEquals(
            "path/demo.lua",
            LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument("target([[path/demo.lua]])")),
        )
        assertEquals(
            "line one\\nline two",
            LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument("target([=[line one\\nline two]=])")),
        )
    }

    fun testExactUnescapedStaticContentRejectsEscapedAndDynamicValues() {
        assertNull(
            LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument("target(\"line\\\\nname\")"))
        )
        assertNull(
            LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument("target('quote\\'name')"))
        )
        assertNull(LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument("target(name)")))
    }

    fun testContentRangeSkipsDelimitersOfTerminatedStrings() {
        assertEquals("demo", content("target(\"demo\")"))
        assertEquals("demo", content("target('demo')"))
        assertEquals("demo", content("target([[demo]])"))
        assertEquals("", content("target([[]])"))
        assertEquals("line", content("target([=[\r\nline]=])"))
    }

    fun testContentRangeRunsToTheEndOfUnterminatedStrings() {
        assertEquals("dem", content("target(\"dem"))
        assertEquals("", content("target(\""))
        assertEquals("dem\\\"", content("target(\"dem\\\""))
        assertEquals("dem", content("target('dem"))
        assertEquals("", content("target([["))
        assertEquals("dem", content("target([[dem"))
    }

    private fun content(code: String): String? {
        val file = configureXMakeLua(code)
        val string = requireNotNull(PsiTreeUtil.findChildOfType(file, LuaString::class.java))
        val range = LuaStaticStringLiterals.contentRange(string) ?: return null
        return file.text.substring(range.startOffset, range.endOffset)
    }

    private fun firstArgument(code: String): PsiElement =
        call(code).arguments.first()

    private fun firstString(code: String): LuaString =
        requireNotNull(PsiTreeUtil.findChildOfType(call(code), LuaString::class.java))

    private fun call(code: String): LuaFunctionCall {
        val file = configureXMakeLua(code)
        return requireNotNull(PsiTreeUtil.findChildOfType(file, LuaFunctionCall::class.java))
    }
}
