package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.util.TextRange
import io.xmake.lang.XMakeTestCase

/** Which opening call a closing call belongs to, read from the model of the scopes. */
class ScopePairsTest : XMakeTestCase() {

    private val text = """
        target("core")
            set_kind("binary")
        target_end()
    """.trimIndent()

    fun testTheCaretOnAnOpeningNamePairsItWithItsClosingName() {
        assertEquals(ScopePair(rangeOf("target"), rangeOf("target_end")), ScopePairs.at(file, offsetOf("target") + 2))
    }

    fun testTheCaretOnAClosingNamePairsItWithItsOpeningName() {
        assertEquals(ScopePair(rangeOf("target"), rangeOf("target_end")), ScopePairs.at(file, offsetOf("target_end") + 4))
    }

    fun testTheCaretJustBehindANameStillCounts() {
        assertEquals(ScopePair(rangeOf("target"), rangeOf("target_end")), ScopePairs.at(file, rangeOf("target_end").endOffset))
    }

    fun testTheCaretJustBeforeANameStillCounts() {
        assertEquals(ScopePair(rangeOf("target"), rangeOf("target_end")), ScopePairs.at(file, offsetOf("target_end")))
    }

    fun testTheCaretInsideTheBodyNamesNoPair() {
        assertNull(ScopePairs.at(file, offsetOf("set_kind") + 2))
        assertNull(ScopePairs.at(file, offsetOf("binary")))
    }

    fun testAScopeThatIsStillOpenHasNoPair() {
        val open = configureXMakeLua("""target("core") set_kind("binary")""")

        assertNull(ScopePairs.at(open, 2))
    }

    /** A callback's parameter may be called `target` too. It is a name in plain Lua, not a scope. */
    fun testAParameterNamedLikeAScopeIsNoScope() {
        val callback = """target("core") on_load(function(target) return end) target_end()"""
        val file = configureXMakeLua(callback)

        assertNull(ScopePairs.at(file, callback.indexOf("target)") + 2))
    }

    fun testAnEndThatMatchesNoOpenScopeNamesNoPair() {
        val mismatched = """target("core") set_kind("binary") option_end()"""
        val file = configureXMakeLua(mismatched)

        assertNull(ScopePairs.at(file, mismatched.indexOf("option_end") + 2))
    }

    fun testEachScopeOfANestPairsItsOwnCalls() {
        val nest = """
            namespace("app")
                target("core")
                    set_kind("binary")
                target_end()
            namespace_end()
        """.trimIndent()
        val file = configureXMakeLua(nest)

        assertEquals(
            ScopePair(nest.rangeOf("target"), nest.rangeOf("target_end")),
            ScopePairs.at(file, nest.indexOf("target_end") + 2),
        )
        assertEquals(
            ScopePair(nest.rangeOf("namespace"), nest.rangeOf("namespace_end")),
            ScopePairs.at(file, nest.indexOf("namespace_end") + 2),
        )
    }

    private val file by lazy { configureXMakeLua(text) }

    private fun rangeOf(name: String): TextRange = text.rangeOf(name)

    private fun offsetOf(name: String): Int = text.indexOf(name)

    private fun String.rangeOf(name: String): TextRange {
        val start = indexOf(name)
        return TextRange(start, start + name.length)
    }
}
