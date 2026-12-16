package io.xmake.lang.lua.editor.completion

import io.xmake.lang.XMakeTestCase

class LuaVisibleNamesTest : XMakeTestCase() {

    fun testVisibleLocalCompletionDeclarationsMapNamesAndKinds() {
        val identifier = identifierAtCaret(
            """
            global_value = 1
            target("demo")
                on_load(function (target)
                    local function make_value(source)
                        local local_value = 2
                        local copy = local_<caret>value
                    end
                end)
            target_end()
            """.trimIndent()
        )

        val declarations = LuaCompletionCandidateSource.visibleNames(file = null, place = identifier)
            .associate { it.name to it.kind }

        assertEquals(
            mapOf(
                "local_value" to LuaNameKind.LOCAL_VARIABLE,
                "source" to LuaNameKind.PARAMETER,
                "make_value" to LuaNameKind.LOCAL_FUNCTION,
                "target" to LuaNameKind.PARAMETER,
                "global_value" to LuaNameKind.GLOBAL_VARIABLE
            ),
            declarations
        )
    }

    fun testVisibleLocalCompletionDeclarationsSkipCurrentLocalInitializerDeclaration() {
        val identifier = identifierAtCaret(
            """
            local valid = 1
            local value = va<caret>
            """.trimIndent()
        )

        val names = LuaCompletionCandidateSource.visibleNames(file = null, place = identifier)
            .map { it.name }

        assertTrue(names.contains("valid"))
        assertFalse(names.contains("value"))
    }
}
