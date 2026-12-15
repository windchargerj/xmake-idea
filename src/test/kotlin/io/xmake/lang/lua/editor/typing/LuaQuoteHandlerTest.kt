package io.xmake.lang.lua.editor.typing

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage

class LuaQuoteHandlerTest : XMakeTestCase() {

    fun testRecognizesOnlyLuaShortStringQuotes() {
        val handler = LuaQuoteHandler(XMakeLanguage.INSTANCE)
        code {
            """
            local double = "value"
            local single = 'value'
            local long = [[value]]
            """.trimIndent()
        }.editor {
            val text = editor.document.text
            listOf(text.indexOf('"'), text.indexOf('\'')).forEach { offset ->
                val iterator = editor.highlighter.createIterator(offset)
                assertTrue(handler.isOpeningQuote(iterator, offset))
            }
            listOf(text.lastIndexOf('"'), text.lastIndexOf('\'')).forEach { offset ->
                val iterator = editor.highlighter.createIterator(offset)
                assertTrue(handler.isClosingQuote(iterator, offset))
            }

            val shortStringOffset = text.indexOf("value")
            assertTrue(handler.isInsideLiteral(editor.highlighter.createIterator(shortStringOffset)))
            val longStringOffset = text.indexOf("value]]")
            assertFalse(handler.isInsideLiteral(editor.highlighter.createIterator(longStringOffset)))
        }
    }

    fun testRecognizesUnterminatedLineBoundedStringTokensAsLiterals() {
        val handler = LuaQuoteHandler(XMakeLanguage.INSTANCE)
        code {
            """
            local s = "abc
            local t = 'def
            """.trimIndent()
        }.editor {
            val text = editor.document.text
            val insideDouble = text.indexOf("abc")
            assertTrue(
                "content inside an unterminated double-quoted string is inside a literal",
                handler.isInsideLiteral(editor.highlighter.createIterator(insideDouble)),
            )
            val insideSingle = text.indexOf("def")
            assertTrue(
                "content inside an unterminated single-quoted string is inside a literal",
                handler.isInsideLiteral(editor.highlighter.createIterator(insideSingle)),
            )

            val openingDouble = text.indexOf('"')
            assertTrue(handler.isOpeningQuote(editor.highlighter.createIterator(openingDouble), openingDouble))
            val openingSingle = text.indexOf('\'')
            assertTrue(handler.isOpeningQuote(editor.highlighter.createIterator(openingSingle), openingSingle))
        }
    }
}
