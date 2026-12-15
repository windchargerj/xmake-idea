package io.xmake.lang.xmake.ide.annotation.highlighting

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes

/**
 * Analysis-assisted highlighting coverage.
 *
 * These assertions protect plugin-local type/receiver propagation, local alias
 * tracking, inherited direct APIs, and verified return-object methods. They
 * live outside the stable highlighting baseline.
 */
class XMakeSemanticHighlightingAnalysisTest : XMakeTestCase() {

    fun testInheritedApiFunctionHighlighting() {
        code {
            targetHook(
                hook = "after_build",
                body = """
                import("core.base.json", {inherit = true})
                enco<caret>de({})
                """,
            )
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL)
        }
    }

    fun testAliasedModuleFunctionHighlightingOnMember() {
        code {
            targetHook(
                "test",
                body = """
                local p = path
                p.jo<caret>in("src", "main.c")
                """,
            )
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL)
        }
    }

    fun testAliasedVerifiedHookReceiverHasInstanceMethodHighlighting() {
        code {
            targetHook(
                "test",
                body = """
                local t = target
                t:a<caret>dd("defines", "DEBUG")
                """,
            )
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
        }
    }

    fun testFunctionReturnedModuleMemberStaysConservative() {
        code {
            targetHook(
                "test",
                body = """
                local function get_path()
                    return path
                end
                local p = get_path()
                p.jo<caret>in("src", "main.c")
                """,
            )
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD)
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL)
        }
    }

    fun testUnknownFunctionReturnedHookReceiverHasNoInstanceMethodHighlighting() {
        code {
            targetHook(
                "test",
                body = """
                local function get_target()
                    return target
                end
                local t = get_target()
                t:a<caret>dd("defines", "DEBUG")
                """,
            )
        }.highlighting {
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
        }
    }

    fun testUnknownTargetDepReturnHasNoInstanceMethodHighlightingOnMember() {
        code {
            targetHook(
                body = """
                local dep = target:dep("core")
                dep:target<caret>file()
                """,
            )
        }.highlighting {
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
        }
    }

    fun testUnknownTargetPkgReturnHasNoInstanceMethodHighlightingOnMember() {
        code {
            targetHook(
                body = """
                local pkg = target:pkg("zlib")
                pkg:install<caret>dir()
                """,
            )
        }.highlighting {
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
        }
    }

    fun testUnknownOptionDepReturnHasNoInstanceMethodHighlightingOnMember() {
        code {
            optionHook(
                body = """
                local dep = opt:dep("small")
                if dep:enab<caret>led() then
                end
                """,
            )
        }.highlighting {
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
        }
    }

    fun testUnknownPackageDepReturnHasNoInstanceMethodHighlightingOnMember() {
        code {
            packageHook(
                body = """
                local dep = pkg:dep("zlib")
                dep:install<caret>dir()
                """,
            )
        }.highlighting {
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
        }
    }

    fun testUnknownTargetRuleReturnHasNoInstanceMethodHighlightingOnMember() {
        code {
            targetHook(
                body = """
                local rule = target:rule("mode.debug")
                rule:clo<caret>ne()
                """,
            )
        }.highlighting {
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
        }
    }

    fun testUnknownTargetRuleCloneReturnHasNoInstanceMethodHighlightingOnMember() {
        code {
            targetHook(
                body = """
                local cloned = target:rule("mode.debug"):clone()
                cloned:na<caret>me()
                """,
            )
        }.highlighting {
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
        }
    }
}
