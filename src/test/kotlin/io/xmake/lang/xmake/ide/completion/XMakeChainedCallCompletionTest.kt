package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

class XMakeChainedCallCompletionTest : XMakeTestCase() {

    fun testUnfinishedStringsUseOnlyTheCurrentInvocation() {
        code { targetBlock(body = """set_kind("<caret>""") }.completion {
            shows("binary", "static", "shared", "phony")
        }
        code { targetBlock(body = """set_kind("binary")("<caret>""") }.completion {
            hides("binary", "static", "shared", "phony")
        }
        code { targetBlock(body = """set_kind("binary").run("<caret>""") }.completion {
            hides("binary", "static", "shared", "phony")
        }
    }

    fun testUnfinishedOptionsBelongOnlyToTheFirstCall() {
        code { """add_requires("tbox", {<caret>""" }.completion {
            shows("optional", "system", "verify")
        }
        code { """add_requires("zlib")("tbox", {<caret>""" }.completion {
            hides("optional", "system", "verify")
        }
    }

    fun testScopeKeysBelongOnlyToTheTableThatDefinesTheOption() {
        code { """option("fast", {<caret>""" }.completion {
            shows("showmenu", "description")
        }
        code { """option("fast", {showmenu = true})("slow", {<caret>""" }.completion {
            hides("showmenu", "description")
        }
    }
}
