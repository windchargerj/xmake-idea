package io.xmake.lang.xmake.ide.completion.candidates

import io.xmake.lang.XMakeTestCase

class XMakeCompletionGlobalCandidateTest : XMakeTestCase() {

    fun testACrossFileDescriptionGlobalIsOfferedInNormalCompletion() {
        code {
            file("project/inc/xmake.lua", "function helper() return 1 end")
            script(
                "project/xmake.lua",
                """
                includes("inc")
                <caret>helper()
                """,
            )
        }.completion {
            item("helper").typeTextIs("global function")
        }
    }

    fun testACrossFileDescriptionGlobalIsNotOfferedInAScriptSandbox() {
        code {
            file("project/inc/xmake.lua", "function helper() return 1 end")
            script(
                "project/xmake.lua",
                """
                includes("inc")
                target("demo")
                    on_load(function()
                        local sandbox_value = 42
                        <caret>
                    end)
                target_end()
                """,
            )
        }.completion {
            shows("sandbox_value")
            hides("helper")
        }
    }

    fun testLocalShadowingIncludedFunctionIsShownAsLocal() {
        helperCompletion(shadowed = true).completion {
            item("helper").typeTextIs("local")
        }
    }

    fun testLocalShadowingIncludedFunctionInsertsWithoutParentheses() {
        helperCompletion(shadowed = true).completionInsertion(select = "helper") {
            documentEndsWith("local result = helper")
        }
    }

    fun testIncludedFunctionIsNotShownAsLocalFunction() {
        helperCompletion(shadowed = false).completion {
            item("helper").typeTextIs("global function")
        }
    }

    fun testIncludedVariableIsNotShownAsLocal() {
        helperCompletion(shadowed = false, declaration = "helper = 42").completion {
            item("helper").typeTextIs("global")
        }
    }

    fun testIncludedFunctionInsertsWithParentheses() {
        helperCompletion(shadowed = false).completionInsertion(select = "helper") {
            documentEndsWith("local result = helper()")
        }
    }

    fun testLaterIncludePresentsItsFunctionOverAnEarlierAssignment() {
        competingWrites(includeLast = true).completion {
            item("helper").typeTextIs("global function")
        }
    }

    fun testLaterIncludeInsertsTheFunctionCall() {
        competingWrites(includeLast = true).completionInsertion(select = "helper") {
            documentEndsWith("local result = helper()")
        }
    }

    fun testLaterAssignmentPresentsAVariableOverAnIncludedFunction() {
        competingWrites(includeLast = false).completion {
            item("helper").typeTextIs("global")
        }
    }

    fun testLaterAssignmentInsertsOnlyTheName() {
        competingWrites(includeLast = false).completionInsertion(select = "helper") {
            documentEndsWith("local result = helper")
        }
    }

    private fun competingWrites(includeLast: Boolean) = code {
        file("project/inc/xmake.lua", "function helper() end")
        val include = """includes("inc")"""
        val assignment = "helper = 42"
        script(
            "project/xmake.lua",
            """
            ${if (includeLast) assignment else include}
            ${if (includeLast) include else assignment}
            local help_text = ""
            local result = hel<caret>
            """,
        )
    }

    private fun helperCompletion(shadowed: Boolean, declaration: String = "function helper() end") = code {
        file("project/inc/xmake.lua", declaration)
        // A second prefix match keeps the lookup open for presentation checks.
        script(
            "project/xmake.lua",
            """
            includes("inc")
            local help_text = ""
            ${if (shadowed) "local helper = 42" else ""}
            local result = hel<caret>
            """,
        )
    }
}
