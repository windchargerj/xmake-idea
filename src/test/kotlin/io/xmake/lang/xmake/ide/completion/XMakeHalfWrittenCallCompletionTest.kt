package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

/** Completion where a call is still being written: its option table and the call itself not
 *  closed yet, an argument's string not closed, a receiver followed by its colon and nothing
 *  else. This is how every call is typed, so each of these positions is the usual one. */
class XMakeHalfWrittenCallCompletionTest : XMakeTestCase() {

    fun testImportedAliasAtEndOfFileKeepsItsSpellingWhenCompletingAMember() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "j"})
                    j.en<caret>
            """.trimIndent()
        }.completionInsertion {
            documentContains("j.encode")
        }
    }

    fun testUnresolvedMemberAtEndOfFileDoesNotOfferMatchingLocals() {
        code {
            """
            local prefixMatch = true
            unknown.pre<caret>
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testAnOptionTableNotYetClosedOffersItsKeys() {
        code {
            """
            add_requires("tbox", {<caret>
            """.trimIndent()
        }.completion {
            shows("optional", "system", "verify")
        }
    }

    fun testAKeyTypedInAnOptionTableNotYetClosedIsCompleted() {
        code {
            """
            add_requires("tbox", {opt<caret>
            """.trimIndent()
        }.completion {
            shows("optional")
            hides("system")
        }
    }

    fun testTheValueOfAnOptionInATableNotYetClosedOffersItsBoolean() {
        code {
            """
            add_requires("tbox", {optional = <caret>
            """.trimIndent()
        }.completion {
            shows("true", "false")
        }
    }

    fun testAReceiverFollowedByItsColonOffersTheMethodsOfTheInstance() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:<caret>
            """.trimIndent()
        }.completion {
            shows("fileconfig", "name")
        }
    }

    fun testAValueInsideAnArgumentStringNotYetClosedOffersTheValues() {
        code {
            """
            target("demo")
                set_kind("<caret>
            """.trimIndent()
        }.completion {
            shows("binary", "shared")
        }
    }
}
