package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

/**
 * Context-detector-assisted completion coverage.
 *
 * These assertions protect plugin-local analysis lifting such as local alias
 * propagation, verified receiver typing, inherited direct API exposure, and
 * local shadowing of imported modules.
 *
 * They intentionally live outside [XMakeCompletionContributorTest] so xmake
 * spec-sensitive completion expectations stay anchored to documented behavior.
 */
class XMakeCompletionContextIntegrationTest : XMakeTestCase() {

    /** A project module runs in a sandbox, where xmake drops its `return` value and exports the
     *  public functions new to the script alone: the members of a table the script keeps local are
     *  not there for the importer (`core/sandbox/sandbox.lua`, `sandbox:module`). */
    fun testASandboxedModuleKeepsItsLocalTableMembersFromCompletion() = code {
        file(
            "tablemod.lua",
            """
            local M = {}
            function M.member()
            end
            function plain()
            end
            return M
            """,
        )

        targetHook(
            "test",
            body = """
            local m = import("tablemod", {rootdir = "."})
            m.<caret>
            """,
        )
    }.completion {
        shows("plain")
        hides("member")
    }

    fun testLocalVariableShadowsAddImportsModule() {
        code {
            targetBlock(
                "test",
                body = """
                add_imports("core.base.json")
                on_load(function (target)
                    local json = path
                    json.<caret>
                end)
                """,
            )
        }.completion {
            shows("join", "normalize", "absolute")
            hides("decode", "encode", "loadfile", "savefile")
        }
    }

    fun testAliasedAndInferredMemberAccess() {
        code {
            targetHook(
                "test",
                body = """
                local p = path
                p.<caret>
                """,
            )
        }.completion {
            shows("join", "normalize", "absolute")
            hides("add_files", "targetfile", "decode")
        }

        code {
            targetHook(
                "test",
                body = """
                local t = target
                t:<caret>
                """,
            )
        }.completion {
            shows("add", "name", "kind", "targetfile")
            hides("join", "decode", "add_files")
        }

        code {
            targetHook(
                "test",
                body = """
                import("core.base.json", {alias = "j"})
                j.<caret>
                """,
            )
        }.completion {
            shows("decode", "encode", "loadfile", "savefile")
            hides("join", "add", "targetfile")
        }

        code {
            targetHook(
                "test",
                body = """
                import("core.base.json", {alias = "j"})
                local j = path
                j.<caret>
                """,
            )
        }.completion {
            shows("join", "normalize", "absolute")
            hides("decode", "encode", "loadfile", "savefile")
        }

        code {
            targetHook(
                "test",
                body = """
                local json = import("core.base.json", {anonymous = true})
                json.<caret>
                """,
            )
        }.completion {
            shows("decode", "encode", "loadfile", "savefile")
            hides("join", "add", "targetfile")
        }

        code {
            targetHook(
                "test",
                body = """
                import("core.base.json", {inherit = true})
                _super.<caret>
                """,
            )
        }.completion {
            shows("decode", "encode", "loadfile", "savefile")
            hides("join", "add", "targetfile")
        }

        code {
            targetHook(
                "test",
                body = """
                import("core.base.json", {inherit = true})
                json.<caret>
                """,
            )
        }.completion {
            hides("decode", "encode", "loadfile", "savefile")
        }

        code {
            targetHook(
                "test",
                body = """
                import("core.base.json", {inherit = true})
                local marker = <caret>true
                import("core.base.option", {inherit = true})
                """,
            )
        }.completion {
            shows("decode", "encode", "_super")
            hides("raw_parse", "restore", "show_logo", "show_options", "taskmenu", "taskname")
            hides("json")
        }

        code {
            targetHook(
                "test",
                body = """
                local dep = target:dep("core")
                dep:<caret>
                """,
            )
        }.completion {
            hides("add", "name", "kind", "targetfile", "join", "decode", "add_files")
        }
    }

    fun testIdentifierCompletionIncludesVisibleLocals() {
        code {
            targetHook(
                "test",
                body = """
                local function build_target()
                end
                local foo_value = 1
                <caret>
                """,
            )
        }.completion {
            shows("build_target", "foo_value", "target")
        }
    }

    fun testVisibleLocalCompletionPresentationsPreserveDeclarationKinds() {
        code {
            targetHook(
                "test",
                body = """
                local function make_value(source)
                    local local_value = 1
                    <caret>
                end
                """,
            )
        }.completion {
            item("make_value").typeTextIs("local function")
            item("source").typeTextIs("parameter")
            item("local_value").typeTextIs("local")
        }
    }

    fun testVisibleLocalCompletionPresentationShadowsBuiltinModule() {
        code {
            targetHook(
                "test",
                body = """
                local path = 1
                pa<caret>
                """,
            )
        }.completion {
            item("path").typeTextIs("local")
        }
    }

    fun testApiCompletionPresentationsPreserveCatalogTypeText() {
        code { "set_pr<caret>" }.completion {
            item("set_project").typeTextIs("global")
        }

        code { "math.a<caret>" }.completion {
            item("abs").typeTextIs("math")
        }

        code {
            targetHook("test", body = "target:<caret>")
        }.completion {
            item("name").typeTextIs("target")
        }
    }

    fun testStructuralApiCompletionPresentationsPreserveCatalogTypeText() {
        code { "tar<caret>" }.completion {
            item("target").typeTextIs("target")
        }

        code {
            """
            target("test")
                <caret>
            """.trimIndent()
        }.completion {
            item("target_end").typeTextIs("target_end")
        }
    }

    fun testIdentifierCompletionSkipsCurrentLocalInitializerDeclaration() {
        code {
            targetHook(
                "test",
                body = """
                local valid = 1
                local value = va<caret>
                """,
            )
        }.completion {
            shows("valid")
            hides("value")
        }
    }

    fun testDoesNotCompleteChainedInstanceMethodsWithoutVerifiedReturnType() {
        code {
            targetHook("test", body = """target:rule("mode.debug"):<caret>""")
        }.completion {
            hides("clone", "name", "join", "encode")
        }
    }

    fun testCanonicalExtensionModuleCompletionDoesNotForceScriptScope() {
        code {
            """
            target("test")
                core.base.json.<caret>
            target_end()
            """.trimIndent()
        }.completion {
            hides("decode", "encode", "loadfile", "savefile")
        }
    }

    fun testBareIdentifierCompletionDoesNotExposeInstanceMethods() {
        code {
            targetHook("test", body = "na<caret>")
        }.completion {
            hides("name", "namespace", "kind", "targetfile")
        }
    }

    fun testAStringThatIsNoArgumentOffersNothing() {
        code {
            """
            local s = "core.<caret>"
            """.trimIndent()
        }.completion {
            assertTrue("Expected no completion inside a string, got $items", items.isEmpty())
        }
    }
}
