package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

/** A scope given as a table, `option("fast", {showmenu = true})`: xmake reads every key as
 *  one API of the scope, so the keys are the APIs of the scope and the value of a key is
 *  completed for the API it stands for. */
class XMakeScopeTableCompletionTest : XMakeTestCase() {

    // ---- what is offered ----

    fun testEmptySlotOffersTheKeysOfTheScope() {
        code {
            """
            option("fast", {<caret>})
            """.trimIndent()
        }.completion {
            shows("showmenu", "default", "description")
            hides("kind", "files", "set_showmenu", "add_files")
        }
    }

    fun testTypedKeyNarrowsTheKeys() {
        code {
            """
            option("fast", {def<caret>})
            """.trimIndent()
        }.completion {
            shows("default")
            hides("showmenu", "description")
        }
    }

    fun testKeyAlreadyWrittenIsNotOfferedAgain() {
        code {
            """
            option("fast", {showmenu = true, <caret>})
            """.trimIndent()
        }.completion {
            shows("default")
            hides("showmenu")
        }
    }

    fun testLanguagesIsOfferedOnceAndNeitherSetterNorAdderReintroducesAWrittenKey() {
        code { """target("demo", {<caret>})""" }.completion {
            item("languages").typeTextIs("target")
            shows("kind", "files")
        }
        code { """target("demo", {languages = "c11", <caret>})""" }.completion {
            shows("kind", "files")
            hides("languages", "set_languages", "add_languages")
        }
    }

    /** A hook is offered under its own name: `on_load = function () end` reads as the call it stands for. */
    fun testHookKeepsItsOwnNameAsTheKey() {
        code {
            """
            target("demo", {<caret>})
            """.trimIndent()
        }.completion {
            shows("on_load", "on_build")
            hides("load", "build")
        }
    }

    fun testValueOfAKeyCompletesTheValuesOfItsApi() {
        code {
            """
            target("demo", {kind = "s<caret>"})
            """.trimIndent()
        }.completion {
            shows("static", "shared")
            hides("binary", "showmenu", "files")
        }
    }

    fun testChosenValueFillsTheKeysString() {
        code {
            """
            target("demo", {kind = "sh<caret>"})
            """.trimIndent()
        }.completionInsertion(select = "shared") {
            documentIs("""target("demo", {kind = "shared"})""")
        }
    }

    // ---- what the document becomes ----

    fun testChosenKeyIsFollowedByEquals() {
        code {
            """
            option("fast", {<caret>})
            """.trimIndent()
        }.completionInsertion(select = "default") {
            documentIs("""option("fast", {default = })""")
            caretAfterFirst("""option("fast", {default = """)
        }
    }

    fun testKeyTypedUpToItsEqualsIsLeftAlone() {
        code {
            """
            option("fast", {def<caret> = })
            """.trimIndent()
        }.completionInsertion(select = "default") {
            documentIs("""option("fast", {default = })""")
        }
    }

    fun testKeyBetweenItsNameAndEqualsIsNotOfferedAgain() {
        code {
            """
            option("fast", {default <caret>= true})
            """.trimIndent()
        }.completion {
            shows("showmenu")
            hides("default")
        }
    }

    fun testBareValueOfAKeyCompletesTheValuesOfItsApi() {
        code {
            """
            target("demo", {kind = sh<caret>})
            """.trimIndent()
        }.completionInsertion(select = "shared") {
            documentIs("""target("demo", {kind = "shared"})""")
        }
    }

    fun testKeyTypedBeforeTheTableIsClosed() {
        code {
            """
            option("fast", {def<caret>
            """.trimIndent()
        }.completion {
            shows("default")
        }
    }

    // ---- tables that are not the body of a scope ----

    fun testPositionalArrayDoesNotOfferScopeKeys() {
        code {
            """option("fast", {"item", def<caret>})"""
        }.completion {
            hides("default")
        }
    }

    fun testExplicitArrayIndexDoesNotOfferScopeKeys() {
        code {
            """option("fast", {[1] = false, <caret>})"""
        }.completion {
            hides("showmenu", "default", "description")
        }
    }

    fun testOptionTableOfAnApiIsNotReadAsAScope() {
        code {
            """
            target("demo", function ()
                add_files("src/*.c", {<caret>})
            end)
            """.trimIndent()
        }.completion {
            hides("showmenu", "files", "kind")
        }
    }

    fun testNestedTableIsNotReadAsTheScope() {
        code {
            """
            target("demo", {files = {"src/*.c", <caret>}})
            """.trimIndent()
        }.completion {
            empty()
        }
    }
}
