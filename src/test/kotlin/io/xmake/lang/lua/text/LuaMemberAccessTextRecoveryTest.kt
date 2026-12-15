package io.xmake.lang.lua.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LuaMemberAccessTextRecoveryTest {
    @Test
    fun detectsMemberAccessReceiverAndSeparator() {
        val text = """
            target("demo")
                on_load(function ()
                    json.encode
                end)
        """.trimIndent()
        val caretOffset = text.indexOf("json.encode") + "json.".length

        val access = LuaMemberAccessTextRecovery.detectMemberAccess(text, caretOffset)
        assertNotNull(access)
        assertEquals("json", access?.receiverPath)
        assertEquals('.', access?.separator)
    }

    @Test
    fun detectsMemberAccessWithTypedPrefixAndColonSeparator() {
        val text = "pkg.mod:ru"
        val access = LuaMemberAccessTextRecovery.detectMemberAccess(text, text.length)

        assertNotNull(access)
        assertEquals("pkg.mod", access?.receiverPath)
        assertEquals(':', access?.separator)
    }

    @Test
    fun detectsUnsupportedMemberAccessSyntaxWithoutPromotingReceiver() {
        val text = """
            target("demo")
                on_load(function ()
                    get_path().join
                end)
        """.trimIndent()
        val caretOffset = text.indexOf("get_path().join") + "get_path().".length

        val access = LuaMemberAccessTextRecovery.detectMemberAccess(text, caretOffset)
        val syntax = LuaMemberAccessTextRecovery.detectMemberAccessSyntax(text, caretOffset)

        assertNull(access)
        assertNotNull(syntax)
        assertEquals('.', syntax?.separator)
    }

    @Test
    fun doesNotTreatLabelsOrDotRunsAsMemberAccessSyntax() {
        assertNull(LuaMemberAccessTextRecovery.detectMemberAccessSyntax("::done", "::done".length))
        assertNull(LuaMemberAccessTextRecovery.detectMemberAccessSyntax("a .. b", "a ..".length))
        assertNull(LuaMemberAccessTextRecovery.detectMemberAccessSyntax("...", "...".length))
    }
}
