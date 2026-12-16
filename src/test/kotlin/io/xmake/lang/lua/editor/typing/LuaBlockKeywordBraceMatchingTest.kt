package io.xmake.lang.lua.editor.typing

import com.intellij.codeInsight.highlighting.BraceMatchingUtil
import io.xmake.lang.XMakeTestCase

/** A block keyword and the keyword that closes it match the way brackets do: the caret on one
 *  highlights the other, and the editor's own matching finds it. */
class LuaBlockKeywordBraceMatchingTest : XMakeTestCase() {

    fun testAFunctionMatchesItsEnd() {
        val code = "local function helper() return 1 end"

        assertEquals(code.indexOf("end"), matchedForwardBehind("local <caret>function helper() return 1 end"))
        assertEquals(code.indexOf("function"), matchedBackwardBehind("local function helper() return 1 <caret>end"))
    }

    fun testAnIfMatchesItsEnd() {
        val code = "if ok then return end"

        assertEquals(code.indexOf("end"), matchedForwardBehind("<caret>if ok then return end"))
        assertEquals(code.indexOf("if"), matchedBackwardBehind("if ok then return <caret>end"))
    }

    fun testAForBodyMatchesItsDo() {
        val code = "for _, file in ipairs({}) do print(file) end"

        assertEquals(code.indexOf("end"), matchedForwardBehind("for _, file in ipairs({}) <caret>do print(file) end"))
        assertEquals(code.indexOf("do"), matchedBackwardBehind("for _, file in ipairs({}) do print(file) <caret>end"))
    }

    fun testAWhileBodyMatchesItsDo() {
        val code = "while ok do break end"

        assertEquals(code.indexOf("do"), matchedBackwardBehind("while ok do break <caret>end"))
    }

    fun testARepeatMatchesItsUntil() {
        val code = "repeat local ok = true until ok"

        assertEquals(code.indexOf("until"), matchedForwardBehind("<caret>repeat local ok = true until ok"))
        assertEquals(code.indexOf("repeat"), matchedBackwardBehind("repeat local ok = true <caret>until ok"))
    }

    fun testEachEndMatchesTheKeywordThatOpenedItsOwnBlock() {
        val code = """
            on_load(function(target)
                if target then
                    for _, file in ipairs({}) do
                        print(file)
                    end
                end
            end)
        """.trimIndent()

        val forEnd = code.indexOf("end", code.indexOf("print(file)"))
        val ifEnd = code.indexOf("end", forEnd + 3)
        val functionEnd = code.indexOf("end", ifEnd + 3)

        assertEquals(code.indexOf("do"), matchedBackwardBehind(code.replaceRange(forEnd, forEnd, "<caret>")))
        assertEquals(code.indexOf("if"), matchedBackwardBehind(code.replaceRange(ifEnd, ifEnd, "<caret>")))
        assertEquals(code.indexOf("function"), matchedBackwardBehind(code.replaceRange(functionEnd, functionEnd, "<caret>")))
    }

    fun testAnIfBetweenElseifsMatchesItsEnd() {
        val code = "if a then return 1 elseif b then return 2 else return 3 end"

        assertEquals(code.indexOf("if"), matchedBackwardBehind(code.replaceRange(code.lastIndexOf("end"), code.lastIndexOf("end"), "<caret>")))
    }

    fun testAWordInsideAStringIsNoBlockKeyword() {
        val file = configureXMakeLua("""local text = "end" <caret>until""")
        val editor = myFixture.editor
        val iterator = editor.highlighter.createIterator(myFixture.caretOffset)
        assertFalse(BraceMatchingUtil.matchBrace(editor.document.charsSequence, file.fileType, iterator, false))
    }

    fun testRepeatIgnoresDecoyOpenersAndClosersInStringsAndComments() {
        val code = "repeat print([=[until repeat]=]) -- until repeat\nuntil done"
        val until = code.lastIndexOf("until")
        assertEquals(until, matchedForwardBehind("<caret>$code"))
        assertEquals(0, matchedBackwardBehind(code.replaceRange(until, until, "<caret>")))
    }

    private fun matchedForwardBehind(code: String): Int =
        BraceMatchingUtil.getMatchedBraceOffset(configureXMakeLua(code).let { myFixture.editor }, true, myFixture.file)

    private fun matchedBackwardBehind(code: String): Int =
        BraceMatchingUtil.getMatchedBraceOffset(configureXMakeLua(code).let { myFixture.editor }, false, myFixture.file)
}
