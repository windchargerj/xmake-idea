package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

class XMakeInstancePropertyCompletionTest : XMakeTestCase() {

    fun testSetOffersWritableProperties() {
        code { targetHook(body = """target:set("<caret>")""") }.completion {
            shows("kind", "basename")
            hides("files", "add_files", "target_end")
        }
    }

    fun testGetReadsBothSetAndAddedProperties() {
        code { targetHook(body = """target:get("<caret>")""") }.completion {
            shows("kind", "files")
            hides("set_kind", "add_files")
        }
    }

    fun testRemoveOffersListPropertiesButNotScalarProperties() {
        code { targetHook(body = """target:remove("<caret>")""") }.completion {
            shows("includedirs", "installfiles")
            hides("kind")
        }
    }

    fun testUnknownReceiverHasNoTargetProperties() {
        code {
            """
            local thing = {}
            thing:set("ki<caret>")
            """
        }.completion {
            empty()
        }
    }

    fun testSelectingAPropertyPreservesTheCall() {
        code { targetHook(body = """target:set("ba<caret>")""") }.completionInsertion(select = "basename") {
            documentContains("""target:set("basename")""")
            caretAfterFirst("basename")
        }
    }

    fun testSecondArgumentUsesTheNamedProperty() {
        code { targetHook(body = """target:set("kind", "st<caret>")""") }.completionInsertion {
            documentContains("""target:set("kind", "static")""")
            caretAfterFirst("static")
        }
    }

    fun testBarePropertyValueIsQuoted() {
        code { targetHook(body = """target:set("kind", st<caret>)""") }.completionInsertion(select = "static") {
            documentContains("""target:set("kind", "static")""")
        }
    }

    // With both calls open, the parser can attach the argument to on_load.
    fun testUnfinishedPropertyInAnOpenCallback() {
        code {
            targetBlock(
                body = """
                on_load(function (target)
                    target:set("ki<caret>
                """,
            )
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    on_load(function (target)
                        target:set("kind
                target_end()
                """
            )
        }
    }

    fun testUnfinishedPropertyBeforeTheCallbackEnd() {
        code { targetHook(body = """target:set("ki<caret>""") }.completionInsertion {
            documentIs(
                """
                target("demo")
                    on_load(function (target)
                        target:set("kind
                    end)
                target_end()
                """
            )
        }
    }

    fun testUnfinishedValueInAnOpenCallback() {
        code {
            targetBlock(
                body = """
                on_load(function (target)
                    target:set("kind", "st<caret>
                """,
            )
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    on_load(function (target)
                        target:set("kind", "static
                target_end()
                """
            )
        }
    }
}
