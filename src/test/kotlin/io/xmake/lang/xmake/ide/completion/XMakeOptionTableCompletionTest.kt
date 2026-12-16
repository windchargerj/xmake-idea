package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

/** The table a call takes its options in, `add_requires("tbox", {optional = true})`: its keys are
 *  the options xmake-docs lists for the call, each with the type it takes. */
class XMakeOptionTableCompletionTest : XMakeTestCase() {

    // ---- what is offered ----

    fun testEmptySlotOffersTheOptionsOfTheCall() {
        code {
            """
            add_requires("tbox", {<caret>})
            """.trimIndent()
        }.completion {
            shows("optional", "system", "verify", "debug", "private", "configs", "alias")
            hides("kind", "showmenu", "set_showmenu", "add_files")
        }
    }

    fun testTypedKeyNarrowsTheOptions() {
        code {
            """
            set_warnings("all", {p<caret>})
            """.trimIndent()
        }.completion {
            shows("public", "private")
            hides("interface", "optional")
        }
    }

    fun testOptionAlreadyWrittenIsNotOfferedAgain() {
        code {
            """
            add_requires("tbox", {optional = true, <caret>})
            """.trimIndent()
        }.completion {
            shows("system")
            hides("optional")
        }
    }

    fun testAFileIsOfferedTheOptionsOfItsCall() {
        code {
            """
            target("demo")
                add_files("src/*.c", {<caret>})
            target_end()
            """.trimIndent()
        }.completion {
            shows("defines", "languages", "includedirs", "rules", "force", "sourcekind")
            hides("\$flags", "optional", "showmenu")
        }
    }

    fun testTheOptionsAreReadForTheScopeTheCallIsIn() {
        code {
            """
            package("demo", function ()
                add_configs("debug", true, {<caret>})
            end)
            """.trimIndent()
        }.completion {
            shows("description", "default", "values", "type", "readonly")
            hides("optional", "defines")
        }
    }

    // ---- a slot that could still be a value of the call ----

    /** Until the table has a `key = value` field it could be an array of the argument's values. */
    fun testABareSlotOffersTheKeysNextToTheValuesOfTheCall() {
        code {
            """
            set_warnings("all", {p<caret>})
            """.trimIndent()
        }.completion {
            shows("public", "private", "pedantic")
        }
    }

    fun testAStringInTheTableOffersOnlyTheValuesOfTheCall() {
        code {
            """
            set_warnings("all", {"al<caret>})
            """.trimIndent()
        }.completion {
            shows("all", "allextra")
            hides("public", "private")
        }
    }

    // ---- the value of an option ----

    fun testABooleanOptionOffersTrueAndFalseFirst() {
        code {
            """
            add_requires("tbox", {optional = <caret>})
            """.trimIndent()
        }.completion {
            shows("true", "false")
            assertEquals(setOf("true", "false"), items.take(2).toSet())
        }
    }

    fun testABooleanOptionTakesTheValueAsItIsWritten() {
        code {
            """
            add_requires("tbox", {optional = tr<caret>})
            """.trimIndent()
        }.completionInsertion(select = "true") {
            documentIs("""add_requires("tbox", {optional = true})""")
        }
    }

    fun testABooleanOptionIsNotCompletedInsideAString() {
        code {
            """
            add_requires("tbox", {optional = "tr<caret>"})
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testAnOptionOfAnotherTypeIsNotOfferedABoolean() {
        code {
            """
            add_requires("tbox", {alias = <caret>})
            """.trimIndent()
        }.completion {
            hides("true", "false")
        }
    }

    // ---- what is left alone ----

    fun testTheValueOfAnOptionIsNotCompletedWithTheValuesOfTheCall() {
        code {
            """
            set_warnings("all", {public = <caret>})
            """.trimIndent()
        }.completion {
            hides("pedantic", "everything")
        }
    }

    fun testACallTheDocsListNoOptionsForOffersNone() {
        code {
            """
            set_kind("binary", {<caret>})
            """.trimIndent()
        }.completion {
            hides("optional", "defines", "public")
        }
    }

    fun testATableNestedInAnOptionIsNotTheOptionsOfTheCall() {
        code {
            """
            target("demo")
                add_files("src/*.c", {force = {<caret>}})
            target_end()
            """.trimIndent()
        }.completion {
            hides("defines", "languages", "force", "sourcekind")
        }
    }

    fun testALocalFunctionOfTheSameNameIsNotTheApi() {
        code {
            """
            local function add_requires(name) end
            add_requires("tbox", {<caret>})
            """.trimIndent()
        }.completion {
            hides("optional", "system")
        }
    }

    fun testAScopeGivenAsATableKeepsItsOwnKeys() {
        code {
            """
            option("fast", {<caret>})
            """.trimIndent()
        }.completion {
            shows("showmenu", "default", "defines")
            hides("optional", "system", "verify", "alias")
        }
    }

    // ---- the instance form, `target:add("files", "a.c", {...})`, as it is typed inside a callback ----

    fun testTheInstanceFormOffersTheOptionsOfThePropertyApi() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:add("files", "a.c", {<caret>
            """.trimIndent()
        }.completion {
            shows("defines", "languages", "includedirs")
            hides("optional", "showmenu")
        }
    }

    fun testTheInstanceFormCompletesATypedKey() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:add("files", "a.c", {def<caret>
            """.trimIndent()
        }.completionInsertion {
            documentContains("""target:add("files", "a.c", {defines = """)
        }
    }

    fun testABooleanOptionOfTheInstanceFormOffersTrueAndFalseFirst() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:add("cflags", "-DFOO", {public = <caret>
            """.trimIndent()
        }.completion {
            assertEquals(setOf("true", "false"), items.take(2).toSet())
        }
    }

    fun testTheInstanceFormOfAnUnknownReceiverOffersNoOptions() {
        code {
            """
            local thing = {}
            thing:add("files", "a.c", {<caret>
            """.trimIndent()
        }.completion {
            hides("defines", "languages", "includedirs")
        }
    }

    fun testTheClosedInstanceFormOffersTheOptionsToo() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:add("files", "a.c", {<caret>})
                end)
            target_end()
            """.trimIndent()
        }.completion {
            shows("defines", "languages", "includedirs")
        }
    }

    // ---- what the document becomes ----

    fun testChosenKeyIsFollowedByEquals() {
        code {
            """
            add_requires("tbox", {<caret>})
            """.trimIndent()
        }.completionInsertion(select = "optional") {
            documentIs("""add_requires("tbox", {optional = })""")
            caretAfterFirst("""add_requires("tbox", {optional = """)
        }
    }

    fun testKeyTypedUpToItsEqualsIsLeftAlone() {
        code {
            """
            add_requires("tbox", {opt<caret> = })
            """.trimIndent()
        }.completionInsertion(select = "optional") {
            documentIs("""add_requires("tbox", {optional = })""")
        }
    }

    fun testDocumentedOptionsAreWithheldWhenInstalledXMakeIsOlderOrUnknown() {
        for (version in listOf("3.0.9+HEAD.2b184e178", "3.1.1", null, "", "unknown")) {
            publishRuntimeApiTypes(xmakeVersion = version)
            code {
                """
                add_requires("tbox", {<caret>})
                """.trimIndent()
            }.completion {
                hides("optional", "system", "verify", "configs", "alias")
            }
            code {
                """
                add_requires("tbox", {optional = <caret>})
                """.trimIndent()
            }.completion {
                hides("true", "false")
            }
        }
        clearApiCatalog()
        code {
            """
            add_requires("tbox", {<caret>})
            """.trimIndent()
        }.completion {
            hides("optional", "system")
        }
    }

    fun testGlobalLuaReplacementDoesNotOfferDocumentedOptions() {
        code {
            """
            function add_requires(name, custom) end
            add_requires("tbox", {<caret>})
            """
        }.completion { hides("optional", "system", "verify") }
    }

    fun testDocumentedOptionsAreOfferedWhenInstalledXMakeMeetsBaseline() {
        for (version in listOf("3.1.2", "3.1.2+HEAD.000000000", "3.2.0")) {
            publishRuntimeApiTypes(xmakeVersion = version)
            code {
                """
                add_requires("tbox", {<caret>})
                """.trimIndent()
            }.completion {
                shows("optional", "system", "verify")
            }
        }
    }
}
