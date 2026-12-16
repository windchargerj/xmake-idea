package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

class XMakeArgumentRankingTest : XMakeTestCase() {

    fun testBareValueRanksAboveMatchingIdentifiers() {
        code {
            """
            local binary_name = "demo"
            target("demo")
                set_kind(bin<caret>)
            target_end()
            """
        }.completion {
            shows("binary_name")
            startsWith("binary")
        }
    }

    fun testKindUsedByAnIncludedTargetComesFirst() {
        code {
            file("sub/xmake.lua", """target("app") set_kind("static") target_end()""")
            """
            includes("sub")
            target("demo")
                set_kind(<caret>)
            target_end()
            """
        }.completion {
            startsWith("static")
            shows("binary", "shared")
        }
    }

    fun testInstanceSetterAndSetKindShareUsage() {
        code {
            """
            target("app")
                on_load(function (target)
                    target:set("kind", "shared")
                end)
            target_end()
            target("demo")
                set_kind(<caret>)
            target_end()
            """
        }.completion {
            startsWith("shared")
        }
    }

    fun testAllPreviouslyUsedLanguagesRankAheadOfUnusedOnes() {
        code {
            file("sub/xmake.lua", """target("app") set_languages("cxx17", "c99") target_end()""")
            """
            includes("sub")
            target("demo")
                set_languages(<caret>)
            target_end()
            """
        }.completion {
            assertEquals("First two languages in $items", setOf("c99", "cxx17"), items.take(2).toSet())
            shows("c11")
        }
    }

    fun testAStringUsedForAnotherPropertyDoesNotPromoteThatKind() {
        code {
            targetBlock(
                body = """
                set_basename("shared")
                set_kind(<caret>)
                """,
            )
        }.completion {
            startsWith("binary")
            shows("shared")
        }
    }

    fun testCallsToLuaReplacementsDoNotPromoteTheirArguments() {
        code {
            file("custom.lua", "function set_kind(value) end")
            """
            set_kind(<caret>)
            on_load(function (target)
                import("custom", {inherit = true})
                set_kind("phony")
            end)
            function configure() set_kind("static") end
            configure()
            function set_kind(kind) end
            configure()
            set_kind("shared")
            """
        }.completion {
            startsWith("binary")
            shows("static", "shared", "phony")
        }
    }

    fun testBooleanParameterPromotesBothBooleanLiterals() {
        code {
            """
            option("fast")
                set_showmenu(<caret>)
            option_end()
            """
        }.completion {
            assertEquals("First two suggestions in $items", setOf("true", "false"), items.take(2).toSet())
        }
    }

    fun testBooleanLiteralIsInsertedWithoutQuotes() {
        code {
            """
            option("fast")
                set_showmenu(fa<caret>)
            option_end()
            """
        }.completionInsertion(select = "false") {
            documentContains("set_showmenu(false)")
        }
    }

    fun testCallbackPromotesFunctionAndKeepsOtherExpressions() {
        code { targetBlock(body = "on_load(<caret>)") }.completion {
            startsWith("function")
            shows("true", "set_kind")
        }
    }

    fun testCallbackTypeStillAppliesBelowTheDocumentedVersion() {
        publishRuntimeApiTypes(xmakeVersion = "3.0.9")
        code { targetBlock(body = "on_load(<caret>)") }.completion {
            startsWith("function")
        }
    }

    fun testCallbackOptionPromotesFunction() {
        code {
            """
            package("demo")
                add_urls("https://example.com/$(version).tar.gz", {version = <caret>})
            package_end()
            """
        }.completion {
            startsWith("function")
        }
    }
}
