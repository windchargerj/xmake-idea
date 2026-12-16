package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

class XMakeArgumentInsertionTest : XMakeTestCase() {

    fun testSelectingABareValueAddsQuotes() {
        code { targetBlock(body = "set_kind(bin<caret>)") }.completionInsertion(select = "binary") {
            documentContains("""set_kind("binary")""")
            caretAfterFirst("\"binary\"")
        }
    }

    fun testFullyTypedBareValueStillNeedsQuotes() {
        code { targetBlock(body = "set_kind(phony<caret>)") }.completionInsertion {
            documentContains("""set_kind("phony")""")
        }
    }

    fun testUniqueMatchIsInsertedWithoutAPopup() {
        code { targetBlock(body = """set_kind("st<caret>")""") }.completionInsertion {
            documentIs(
                """
                target("demo")
                    set_kind("static")
                target_end()
                """
            )
            caretAfterFirst("static")
        }
    }

    fun testMatchingIgnoresCaseButInsertionUsesTheDeclaredSpelling() {
        code { targetBlock(body = """set_kind("ST<caret>")""") }.completionInsertion {
            documentContains("""set_kind("static")""")
        }
    }

    fun testChoosingAValueReplacesBothSidesOfTheCaret() {
        code { targetBlock(body = """set_kind("stat<caret>ic_old")""") }.completionInsertion(select = "static") {
            documentContains("""set_kind("static")""")
            caretAfterFirst("static")
        }
    }

    fun testModuleCompletionReplacesOnlyTheLastSegment() {
        code { targetHook(body = """import("core.ba<caret>se_old")""") }.completionInsertion(select = "base") {
            documentContains("""import("core.base")""")
            caretAfterFirst("core.base")
        }
    }

    fun testPolicyCompletionReplacesTheWholeDottedName() {
        code { """set_policy("build.c<caret>.cache")""" }.completionInsertion(select = "build.ccache") {
            documentIs("""set_policy("build.ccache")""")
            caretAfterFirst("build.ccache")
        }
    }

    fun testInsertionPreservesLongBrackets() {
        code { targetBlock(body = "set_kind([[st<caret>]])") }.completionInsertion {
            documentContains("set_kind([[static]])")
            caretAfterFirst("static")
        }
    }

    fun testUnclosedStringAtEndOfFile() {
        code {
            """
            target("demo")
                set_kind("st<caret>
            """
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    set_kind("static
                """
            )
        }
    }

    fun testUnclosedStringStopsAtTheLineBreak() {
        code { targetBlock(body = """set_kind("st<caret>""") }.completionInsertion {
            documentIs(
                """
                target("demo")
                    set_kind("static
                target_end()
                """
            )
        }
    }
}
