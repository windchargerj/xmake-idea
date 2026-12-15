package io.xmake.lang.lua.editor.formatting

import io.xmake.lang.XMakeTestCase

class LuaFormattingModelTest : XMakeTestCase() {

    fun testReformatKeepsUnaryOperatorsTight() {
        assertReformatted(
            before = """
            target("demo")
                on_load(function (target)
                    local value = a*-b
                    local nested = foo(-x)
                    local flags = {~mask}
                end)
            target_end()
            """,
            expected = """
            target("demo")
                on_load(function(target)
                    local value = a * -b
                    local nested = foo(-x)
                    local flags = {~mask}
                end)
            target_end()
            """
        )
    }

    fun testReformatIndentsForBodyOnce() {
        assertReformatted(
            before = """
            for _, name in ipairs({"pthread", "dl"}) do
            add_links(name)
            end
            """,
            expected = """
            for _, name in ipairs({"pthread", "dl"}) do
                add_links(name)
            end
            """
        )
    }

    private fun assertReformatted(before: String, expected: String) {
        code { before }.formatting {
            documentIs(expected)
        }
    }
}
