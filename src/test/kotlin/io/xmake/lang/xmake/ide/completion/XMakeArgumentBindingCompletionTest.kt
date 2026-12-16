package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

class XMakeArgumentBindingCompletionTest : XMakeTestCase() {

    fun testPlainStringParameterHasNoPredefinedValues() {
        code { targetBlock(body = """set_basename("st<caret>")""") }.completion {
            empty()
        }
    }

    fun testOptionCannotUseTargetKinds() {
        code {
            """
            option("demo")
                set_kind("st<caret>")
            option_end()
            """
        }.completion {
            empty()
        }
    }

    fun testLocalFunctionShadowsSetKind() {
        code {
            """
            local function set_kind(kind) end
            set_kind("st<caret>")
            """
        }.completion {
            empty()
        }
    }

    fun testGlobalFunctionFromAnIncludeReplacesSetKind() {
        code {
            file("override.lua", "function set_kind(left, right) end")
            """
            includes("override.lua")
            set_kind("<caret>")
            """
        }.completion {
            hides("binary", "static", "shared")
        }
    }

    fun testHelperOffersPolicyNamesOnlyWhenEveryCallUsesTheBuiltin() {
        val helper = """function configure() set_policy("c<caret>", true) end"""
        code {
            """
            $helper
            configure()
            configure()
            """
        }.completion {
            shows("check.auto_ignore_flags", "compatibility.version")
        }
        code {
            """
            $helper
            configure()
            function set_policy(name, value) end
            configure()
            """
        }.completion {
            hides("check.auto_ignore_flags", "compatibility.version")
        }
    }

    fun testMemberNamedSetKindDoesNotUseTheGlobalApi() {
        code {
            """
            local helper = {}
            helper.set_kind("st<caret>")
            """
        }.completion {
            empty()
        }
    }

    fun testNestedCallDoesNotInheritTheOuterArgument() {
        code { targetBlock(body = "set_kind(get_kind(<caret>))") }.completion {
            hides("binary", "static")
        }
    }

    fun testCallInsideAnOptionValueCompletesItsOwnArgument() {
        publishRuntimeApiTypes(platforms = listOf("windows", "linux"))
        code { """set_warnings("all", {public = is_plat("<caret>")})""" }.completion {
            shows("windows", "linux")
            hides("all", "error", "public")
        }
    }

    fun testQuotedCallbackDoesNotOfferKeywords() {
        code { targetBlock(body = """on_load("<caret>")""") }.completion {
            empty()
        }
    }

    fun testMemberInsideCallbackCompletesInScriptScope() {
        code {
            targetHook(
                body = """
                import("core.base.json")
                json.en<caret>
                """,
            )
        }.completionInsertion {
            documentContains("json.encode")
        }
    }
}
