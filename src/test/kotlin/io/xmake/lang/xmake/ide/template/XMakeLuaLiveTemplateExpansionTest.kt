package io.xmake.lang.xmake.ide.template

import io.xmake.lang.XMakeTestCase

class XMakeLuaLiveTemplateExpansionTest : XMakeTestCase() {

    fun testFunctionLiveTemplateExpands() {
        assertTemplateExpansion(
            code = "fn<caret>",
            expectedStart = "function name()",
            expectedSelection = "name"
        )
    }

    fun testLocalFunctionLiveTemplateExpands() {
        assertTemplateExpansion(
            code = "lfn<caret>",
            expectedStart = "local function name()",
            expectedSelection = "name"
        )
    }

    fun testIfLiveTemplateExpands() {
        assertTemplateExpansion(
            code = "ife<caret>",
            expectedStart = "if condition then",
            expectedSelection = "condition"
        )
    }

    fun testForLiveTemplateExpands() {
        assertTemplateExpansion(
            code = "fori<caret>",
            expectedStart = "for i = 1, 10 do",
            expectedSelection = "i"
        )
    }

    fun testWhileLiveTemplateExpands() {
        assertTemplateExpansion(
            code = "wh<caret>",
            expectedStart = "while condition do",
            expectedSelection = "condition"
        )
    }

    fun testLocalFunctionLiveTemplateKeepsNestedIndentation() {
        assertTemplateExpansion(
            code = """
            target("demo")
                on_load(function(target)
                    lfn<caret>
                end)
            target_end()
            """,
            expectedContains = listOf("\n        local function name()", "\n        end"),
            expectedSelection = "name",
            expectedEnd = null,
            trimText = false
        )
    }

    fun testAnonymousFunctionLiveTemplateExpands() {
        assertTemplateExpansion(
            code = "afn<caret>",
            expectedStart = "function("
        )
    }

    fun testRepeatLiveTemplateExpands() {
        assertTemplateExpansion(
            code = "rep<caret>",
            expectedStart = "repeat",
            expectedEnd = null,
            expectedContains = listOf("until condition")
        )
    }

    private fun assertTemplateExpansion(
        code: String,
        expectedStart: String? = null,
        expectedEnd: String? = "end",
        expectedSelection: String? = null,
        expectedContains: List<String> = emptyList(),
        trimText: Boolean = true
    ) {
        this.code { code }.liveTemplate {
            expectedStart?.let { documentStartsWith(it, trimActual = trimText) }
            expectedEnd?.let { documentEndsWith(it, trimActual = trimText) }
            expectedContains.forEach { documentContains(it, trimActual = trimText) }
            expectedSelection?.let {
                selectionIs(it)
            }
        }
    }
}
