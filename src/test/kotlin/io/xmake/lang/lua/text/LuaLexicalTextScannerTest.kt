package io.xmake.lang.lua.text

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LuaLexicalTextScannerTest {
    @Test
    fun keepsCommentDetectionOutOfQuotedDashes() {
        assertFalse(LuaCommentTextScanner.isInSingleLineComment("""print("-- not comment")"""))
        assertTrue(LuaCommentTextScanner.isInSingleLineComment("""print("ok") -- comment"""))
        assertFalse(LuaCommentTextScanner.isInSingleLineComment("""print("--[[ not comment ]]")"""))
    }

    @Test
    fun keepsLineCommentDetectionOutOfLongStringsAndClosedLongComments() {
        val inLongString = "local s = [[foo -- bar]]"
        assertFalse(LuaCommentTextScanner.isInSingleLineComment(inLongString, inLongString.length))

        val afterLongComment = "print(1) --[[ note ]]"
        assertFalse(LuaCommentTextScanner.isInSingleLineComment(afterLongComment, afterLongComment.length))

        val insideLongComment = "print(1) --[[ note"
        assertFalse(LuaCommentTextScanner.isInSingleLineComment(insideLongComment, insideLongComment.length))
        assertTrue(LuaCommentTextScanner.isInsideBlockComment(insideLongComment, insideLongComment.length))

        val multiLineLongString = """local s = [[line one
-- not a comment
line three]]"""
        assertFalse(LuaCommentTextScanner.isInSingleLineComment(multiLineLongString, multiLineLongString.length))

        val compared = """local a = 1
-- comment
local b = 2"""
        assertFalse(LuaCommentTextScanner.isInSingleLineComment(compared, compared.length))
        val afterDash = """local a = 1
-- comment"""
        assertTrue(LuaCommentTextScanner.isInSingleLineComment(afterDash, afterDash.length))
    }

    @Test
    fun detectsLongBlockCommentOnlyFromCommentOpener() {
        val commentText = """
            --[=[
            block comment
            ]=]
        """.trimIndent()
        val commentOffset = commentText.indexOf("block comment") + "block".length

        val stringText = """
            local value = [=[
            -- not a block comment
            ]=]
        """.trimIndent()
        val stringOffset = stringText.indexOf("not a block comment") + "not".length

        assertTrue(LuaCommentTextScanner.isInsideBlockComment(commentText, commentOffset))
        assertFalse(LuaCommentTextScanner.isInsideBlockComment(stringText, stringOffset))
    }

    @Test
    fun closesLongBlockCommentByMatchingEqualsLevel() {
        val text = """
            --[=[
            still comment ]==]
            ]=]
            after
        """.trimIndent()

        val stillCommentOffset = text.indexOf("still comment") + "still".length
        val afterOffset = text.indexOf("after") + "after".length

        assertTrue(LuaCommentTextScanner.isInsideBlockComment(text, stillCommentOffset))
        assertFalse(LuaCommentTextScanner.isInsideBlockComment(text, afterOffset))
    }

    @Test
    fun detectsLongBracketStringWithoutPromotingItToBlockComment() {
        val text = """
            local value = [==[
            content
            ]==]
        """.trimIndent()
        val offset = text.indexOf("content") + "content".length

        assertTrue(LuaStringTextScanner.isInsideLongBracketString(text, offset))
        assertFalse(LuaCommentTextScanner.isInsideBlockComment(text, offset))
    }

    @Test
    fun endsALongBracketStringAtItsCloser() {
        val text = """
            local value = [==[
            content
            ]==]
            after
        """.trimIndent()
        val contentOffset = text.indexOf("content") + "content".length
        val afterOffset = text.indexOf("after") + "after".length

        assertTrue(LuaStringTextScanner.isInsideLongBracketString(text, contentOffset))
        assertFalse(LuaStringTextScanner.isInsideLongBracketString(text, afterOffset))
    }

    @Test
    fun keepsAnUnclosedLongBracketStringOpenUpToTheEndOfTheText() {
        val text = "local value = [==[\ncontent without a closer\nmore"

        assertTrue(LuaStringTextScanner.isInsideLongBracketString(text, text.length))
    }

    @Test
    fun detectsEscapedCharactersByBackslashParity() {
        assertFalse(LuaLexicalPrimitives.isEscaped("\"", 0))
        assertTrue(LuaLexicalPrimitives.isEscaped("\\\"", 1))
        assertFalse(LuaLexicalPrimitives.isEscaped("\\\\\"", 2))
        assertTrue(LuaLexicalPrimitives.isEscaped("\\\\\\\"", 3))
    }
}
