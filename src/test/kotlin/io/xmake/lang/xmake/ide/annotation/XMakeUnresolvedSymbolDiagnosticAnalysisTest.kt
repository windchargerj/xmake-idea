package io.xmake.lang.xmake.ide.annotation

import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.domainState
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.project.language.XMakeApis

/**
 * Analysis-assisted unresolved-symbol coverage.
 *
 * These checks protect plugin-local analysis lifting such as verified receiver
 * typing, alias propagation, conservative return-value handling, import
 * inheritance, and add_imports reachability.
 *
 * They are kept separate from the spec-sensitive baseline suite so
 * analysis-engine refactors can move without being confused with lexical/spec
 * regressions.
 */
class XMakeUnresolvedSymbolDiagnosticAnalysisTest : XMakeTestCase() {

    fun testInstanceMethodIsNotUnresolved() {
        code {
            targetHook("test", body = """target:add("defines", "DEBUG")""")
        }.highlighting {
            clean()
        }
    }

    fun testAliasedModuleFunctionIsNotUnresolved() {
        code {
            targetHook(
                "test",
                body = """
                local p = path
                local joined = p.join("src", "main.c")
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testKnownModuleMemberTypoIsUnresolvedFunction() {
        code {
            targetHook(
                "test",
                body = """
                local p = path
                local joined = p.join_typo("src", "main.c")
                """,
            )
        }.highlighting {
            onlyErrorsAt("join_typo")
            semanticErrorAt("join_typo").contains("Unresolved function 'join_typo'")
            noWarnings()
        }
    }

    fun testUnknownReceiverMemberTypoIsNotUnresolved() {
        code {
            targetHook(
                "test",
                body = """
                local function get_path()
                    return path
                end
                local p = get_path()
                local joined = p.join_typo("src", "main.c")
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testDirectImportUnknownModuleMemberTypoIsNotUnresolved() {
        code {
            file("modules/dynamic.lua", "greet = make_greet()")
            targetHook(
                "test",
                body = """
                local dynamic = import("modules.dynamic")
                dynamic.any_member()
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testAliasedInstanceMethodIsNotUnresolved() {
        code {
            targetHook(
                "test",
                body = """
                local t = target
                t:add("defines", "DEBUG")
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testFunctionReturnedModuleIsNotUnresolved() {
        code {
            targetHook(
                "test",
                body = """
                local function get_path()
                    return path
                end
                local p = get_path()
                local joined = p.join("src", "main.c")
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testFunctionReturnedInstanceMethodIsNotUnresolved() {
        code {
            targetHook(
                "test",
                body = """
                local function get_target()
                    return target
                end
                local t = get_target()
                t:add("defines", "DEBUG")
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testPrimaryHookInstanceMethodsAreNotUnresolved() {
        code {
            optionHook(
                body = """
                if opt:enabled() then
                    opt:enable(false)
                end
                """,
            )
        }.highlighting {
            clean()
        }

        code {
            packageHook("zlib", body = """local dir = pkg:installdir()""")
        }.highlighting {
            clean()
        }

        code {
            toolchainHook(body = """tc:load_cross_toolchain()""")
        }.highlighting {
            clean()
        }

        code {
            packageHook("zlib", hook = "on_source", body = """local dir = pkg:installdir()""")
        }.highlighting {
            clean()
        }
    }

    fun testUnknownMemberReturnTypesDoNotCauseUnresolvedMethodErrors() {
        code {
            targetHook(
                body = """
                local dep = target:dep("core")
                local file = dep:targetfile()
                """,
            )
        }.highlighting {
            clean()
        }

        code {
            targetHook(
                body = """
                local pkg = target:pkg("zlib")
                local dir = pkg:installdir()
                """,
            )
        }.highlighting {
            clean()
        }

        code {
            optionHook(
                body = """
                local dep = opt:dep("small")
                if dep:enabled() then
                    dep:enable(false)
                end
                """,
            )
        }.highlighting {
            clean()
        }

        code {
            packageHook(
                body = """
                local dep = pkg:dep("zlib")
                local dir = dep:installdir()
                """,
            )
        }.highlighting {
            clean()
        }

        code {
            targetHook(
                body = """
                local rule = target:rule("mode.debug")
                local cloned = rule:clone()
                local name = cloned:name()
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testBareScriptInstanceMethodIsReportedAsUnresolved() {
        code {
            targetHook(body = """local value = name()""")
        }.highlighting {
            onlyErrorsAt("name")
            semanticErrorAt("name").contains("Unresolved function 'name'")
            noWarnings()
        }
    }

    fun testImportedExtensionModuleFunctionIsNotUnresolved() {
        code {
            targetHook(
                body = """
                import("core.base.json")
                local encoded = json.encode({})
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testImportedJsonArrayHelpersAreNotUnresolved() {
        code {
            targetHook(
                body = """
                import("core.base.json")
                local encoded = json.mark_as_array({})
                local is_array = json.is_marked_as_array({})
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testQualifiedImportedModuleMemberTypoIsUnresolved() {
        publishInstallationWithCoreModules()

        code {
            targetHook(
                body = """
                import("core")
                local encoded = core.base.json.encode.ex<caret>tra({})
                """,
            )
        }.highlighting {
            onlyErrorsAt("extra")
            caretHasError()
            caretHasMessage("Unresolved function 'extra'")
            noWarnings()
        }
    }

    fun testQualifiedImportedModuleSelectorDoesNotAbsorbUnknownPath() {
        publishInstallationWithCoreModules()

        code {
            targetHook(
                body = """
                import("core")
                local encoded = core.missing.module.encode({})
                """,
            )
        }.highlighting {
            onlyErrorsAt("encode")
            semanticErrorAt("encode").contains("Unresolved function 'encode'")
            noWarnings()
        }
    }

    fun testAnonymousImportReturnAliasModuleFunctionIsNotUnresolved() {
        code {
            targetHook(
                body = """
                local json_api = import("core.base.json", {anonymous = true})
                local encoded = json_api.encode({})
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testInheritedModuleIsReachedUnqualifiedAndAsSuper() {
        listOf(
            """import("core.base.json", {inherit = true})""",
            """inherit("core.base.json")""",
        ).forEach { importStatement ->
            code {
                targetHook(
                    body = """
                    $importStatement
                    local encoded = encode({})
                    local encodedAgain = _super.encode({})
                    """,
                )
            }.highlighting {
                clean()
            }
        }
    }

    fun testInheritedModuleIsNotReachableUnderItsOwnName() {
        listOf(
            """import("core.base.json", {inherit = true})""",
            """inherit("core.base.json")""",
        ).forEach { importStatement ->
            code {
                targetHook(
                    body = """
                    $importStatement
                    local encoded = json.encode({})
                    """,
                )
            }.highlighting {
                errorAt("json").contains("Unresolved variable 'json'")
            }
        }
    }

    /** Until xmake has answered, nothing tells an API name from a typo, so no name is reported. */
    fun testNothingIsUnresolvedWhileTheCatalogKnowsNoApi() {
        publishXMakeApis(XMakeApis())

        code {
            targetBlock(
                body = """
                set_kindx("binary")
                unknown_thing()
                """,
            )
        }.highlighting {
            clean()
        }
    }

    /** A builtin module answers its own name inside a scope: `os.projectdir()` reaches the
     *  module `os`, not the script API `core.platform.platform.os` that shares the name. */
    fun testABuiltinModuleIsNotJudgedAsTheApiThatSharesItsName() {
        code {
            targetBlock(
                body = """
                add_includedirs(os.projectdir())
                add_defines(table.concat({"A", "B"}, ","))
                """,
            )
        }.highlighting {
            clean()
        }
    }

    /** `platform`, `language` and `theme` are scope kinds xmake defines in interpreters of its
     *  own and loads whole files as, with no `<kind>_end`; no catalog lists their APIs. Nothing
     *  in such a file is reported. */
    fun testNothingIsJudgedInAFileThatDefinesAScopeKindTheIdeDoesNotModel() {
        listOf(
            "platform",
            "language",
            "theme",
        ).forEach { kind ->
            code {
                """
                $kind("demo")
                    set_archs("arm64-v8a")
                    set_menu({category = "Demo"})
                set_kindx("binary")
                """.trimIndent()
            }.highlighting {
                clean()
            }
        }
    }

    /** xmake reads the `addon` scope from a file named `addon.lua` (`core/package/addon.lua`,
     *  `addon._manifestfile`), which the IDE takes for no description. In an `xmake.lua` the
     *  call is what xmake rejects at load: `unknown interface: addon()`. */
    fun testADescriptionIsJudgedWhenItCallsTheNameOfTheAddonScope() {
        code {
            """
            addon("demo")
            set_kindx("binary")
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("addon", "set_kindx")
            semanticErrorAt("addon").contains("Unresolved function 'addon'")
            semanticErrorAt("set_kindx").contains("Unresolved function 'set_kindx'")
            noWarnings()
        }
    }

    /** A file is judged unless it defines a scope kind the IDE does not model: a call of any
     *  other name, ended with `_end` or not, and a kind the IDE models keep it judged. */
    fun testAFileIsJudgedWithoutAnUnmodelledScope() {
        val judged = "set_kindx(\"binary\")"
        listOf(
            "cleanup()\ncleanup_end()",
            "cleanup(\"x\")\ncleanup_end()",
            "target(\"t\")\ntarget_end()",
        ).forEach { calls ->
            code {
                "$calls\n$judged"
            }.highlighting {
                errorAt("set_kindx").contains("Unresolved function 'set_kindx'")
            }
        }
    }

    fun testAddImportsModuleMemberIsNotUnresolved() {
        code {
            targetBlock(
                body = """
                add_imports("core.base.json")
                on_load(function (target)
                    local encoded = json.encode({})
                end)
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testAddImportsDoesNotExposeModuleInDescriptionDomain() {
        code {
            targetBlock(
                body = """
                add_imports("core.base.json")
                local encoded = json.encode({})
                """,
            )
        }.highlighting {
            onlyErrorsAt("json")
            semanticErrorAt("json").contains("Unresolved variable 'json'")
            noWarnings()
        }
    }

    fun testRootDirImportedLocalModuleFunctionIsNotUnresolved() {
        code {
            file(
                "modules/hello3.lua",
                """
                function greet()
                end
                """,
            )
            targetHook(
                body = """
                import("hello3", {rootdir = "modules"})
                local message = hello3.greet()
                """,
            )
        }.highlighting {
            clean()
        }
    }

    fun testExtensionModuleFunctionsRequireVisibleImportBinding() {
        code {
            targetHook(body = """local encoded = encode({})""")
        }.highlighting {
            onlyErrorsAt("encode")
            semanticErrorAt("encode").contains("Unresolved function 'encode'")
            noWarnings()
        }

        code {
            targetHook(body = """local encoded = json.encode({})""")
        }.highlighting {
            onlyErrorsAt("json")
            semanticErrorAt("json").contains("Unresolved variable 'json'")
            noWarnings()
        }
    }

    // ---- an included file shares the description's globals ----

    fun testAGlobalAnIncludedFileDeclaresIsNotUnresolvedInTheDescription() {
        code {
            file("helpers.lua", "function helper_plain()\nend")
            file("sub/xmake.lua", "function helper_sub()\nend")
            """
            includes("helpers.lua")
            includes("sub")
            helper_plain()
            helper_sub()
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }

    /** A global of a file the IDE holds as no xmake file is not referred to from another file: the
     *  other file's plugin owns the name there, and a rename from here could not reach it. */
    fun testAGlobalAnIncludedFileDeclaresRefersToItsDeclaration() {
        code {
            file("helpers.lua", "function helper_plain()\nend")
            """
            includes("helpers.lua")
            helper_pl<caret>ain()
            """.trimIndent()
        }.reference {
            resolvesNothing()
        }

        code {
            file("sub/xmake.lua", "function helper_sub()\nend")
            """
            includes("sub")
            helper_su<caret>b()
            """.trimIndent()
        }.reference {
            resolvesTo("helper_sub")
        }
    }

    fun testAGlobalAnIncludedFileDeclaresStaysUnresolvedBeforeItsInclude() {
        code {
            file("helpers.lua", "function helper_plain()\nend")
            """
            helper_plain()
            includes("helpers.lua")
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("helper_plain")
            semanticErrorAt("helper_plain").contains("Unresolved function 'helper_plain'")
            noWarnings()
        }
    }

    /** A hook runs in the sandbox, which has no window onto the description's globals. */
    fun testAGlobalAnIncludedFileDeclaresStaysUnresolvedInAHook() {
        code {
            file("helpers.lua", "function helper_plain()\nend")
            """
            includes("helpers.lua")
            target("test")
                on_load(function (target)
                    helper_plain()
                end)
            target_end()
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("helper_plain")
            semanticErrorAt("helper_plain").contains("Unresolved function 'helper_plain'")
            noWarnings()
        }
    }

    fun testABuiltinIncludeDeclaresTheFunctionsItIsLoadedFor() {
        publishInstallation(
            "includes/check/xmake.lua" to "includes(\"@builtin/check/check_cflags.lua\")",
            "includes/check/check_cflags.lua" to "function check_cflags(definition, flags, opt) end",
        )

        code {
            """
            includes("@builtin/check")
            check_cflags("-Wall", "")
            """.trimIndent()
        }.highlighting {
            clean()
        }

        code {
            """check_cflags("-Wall", "")"""
        }.highlighting {
            onlyErrorsAt("check_cflags")
            semanticErrorAt("check_cflags").contains("Unresolved function 'check_cflags'")
            noWarnings()
        }
    }

    /** `add_subdirs` and `add_subfiles` are root APIs of the interpreter registry
     *  (`interp._PRIVATE._ROOTAPIS`), which the official API lister does not read; xmake still
     *  runs them, with a deprecation warning. */
    fun testTheDeprecatedIncludeAliasesAreRootApis() {
        code {
            """
            add_subdirs("sub")
            add_subfiles("a.lua")
            """.trimIndent()
        }.highlighting {
            noErrors()
            onlyWarningsAt("add_subdirs", "add_subfiles")
            warningAt("add_subdirs").contains("deprecated")
            warningAt("add_subfiles").contains("deprecated")
        }
    }

    // ---- runtime-registered configuration scopes (such as xpack) ----

    fun testRuntimeScopeEntryItemsEndAndSiblingTargetAreJudgedAsScopes() {
        publishXPackCatalog()

        code {
            """
            includes("@builtin/xpack")
            target("app")
                set_kind("binary")
            target_end()
            xpack("demo")
                set_formats("zip")
                set_title("Demo")
            xpack_end()
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }

    fun testRuntimeScopeReportsTypoOtherScopeApiAndMismatchedEnd() {
        publishXPackCatalog()

        code {
            """
            includes("@builtin/xpack")
            target("app")
                set_kindx("binary")
            target_end()
            xpack("demo")
                set_formatsx("zip")
                set_kind("binary")
            target_end()
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("set_kindx", "set_formatsx", "set_kind", "target_end")
            semanticErrorAt("set_kindx").contains("Unresolved function 'set_kindx'")
            semanticErrorAt("set_formatsx").contains("Unresolved function 'set_formatsx'")
            semanticErrorAt("set_kind").contains("configuration domain (xpack)")
            semanticErrorAt("target_end").contains("configuration domain (xpack)")
            noWarnings()
        }
    }

    fun testRuntimeScopeTableFormValidatesKnownAndUnknownKeys() {
        publishXPackCatalog()

        code {
            """
            includes("@builtin/xpack")
            xpack("demo", {formats = "zip", title = "Demo"})
            """.trimIndent()
        }.highlighting {
            clean()
        }

        code {
            """
            includes("@builtin/xpack")
            xpack("demo", {formatsx = "zip"})
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("formatsx")
            semanticErrorAt("formatsx").contains("""unknown formatsx for xpack("demo")""")
            noWarnings()
        }
    }

    fun testDomainModelCacheRecomputesWhenRuntimeScopeKindsArrive() {
        code {
            """
            includes("@builtin/xpack")
            xpack("demo")
                set_for<caret>mats("zip")
            xpack_end()
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("xpack", "set_formats", "xpack_end")
            semanticErrorAt("set_formats").contains("not available in description domain")
            semanticErrorAt("xpack_end").contains("Unresolved function 'xpack_end'")
            semanticErrorAt("xpack").contains("Unresolved function 'xpack'")
            noWarnings()
        }

        val formats = identifierAtCaret()
        val api = project.xmakeAnalysis.catalog
        assertFalse("xpack" in api.projectScopeKinds)
        assertEquals(DomainKind.DESCRIPTION, formats.domainState().primaryScope.domain)
        val before = requireNotNull(IdentifierSemanticQuery.view(formats))
        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, before.diagnostics.single().kind)

        myFixture.highlightAfterCatalogChange(::publishXPackCatalog) {
            assertTrue("xpack" in api.projectScopeKinds)
            val state = formats.domainState()
            assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
            assertEquals(ConfigurationScopeKind.Custom("xpack"), state.primaryScope.configurationScopeKind)
            val after = requireNotNull(IdentifierSemanticQuery.view(formats))
            assertTrue(after.diagnostics.toString(), after.diagnostics.isEmpty())
        }.clean()
    }

    fun testUnavailableCatalogKeepsPreviousSilenceForRuntimeScopeCalls() {
        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            FakeXMakeCatalogSource(),
            testRootDisposable,
        )

        code {
            """
            includes("@builtin/xpack")
            xpack("demo")
                set_formats("zip")
            xpack_end()
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }

    fun testUnknownRootCallIsSilentUnlessProjectDescriptionLoaded() {
        listOf(false, null).forEach { loaded ->
            publishRuntimeApiTypes(projectDescriptionLoaded = loaded)

            code {
                """
                xpack("demo")
                unknown_root_call()
                """.trimIndent()
            }.highlighting {
                clean()
            }

            code {
                """
                unknown_root_call()
                target("app")
                    set_kindx("binary")
                    set_project("inside-target")
                target_end()
                """.trimIndent()
            }.highlighting {
                onlyErrorsAt("set_kindx", "set_project")
                noWarnings()
                errorAt("set_kindx").contains("Unresolved function 'set_kindx'")
                errorAt("set_project").contains("configuration domain (target)")
            }
        }

        publishRuntimeApiTypes(projectDescriptionLoaded = true)

        code {
            """
            unknown_root_call()
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("unknown_root_call")
            semanticErrorAt("unknown_root_call").contains("Unresolved function 'unknown_root_call'")
            noWarnings()
        }
    }

    private fun publishXPackCatalog() {
        publishRuntimeApiTypes(
            "xpack.set_formats" to "values",
            "xpack.set_title" to "values",
            projectScopeKinds = listOf("option", "package", "rule", "target", "task", "toolchain", "xpack", "xpack_component"),
            projectDescriptionLoaded = true,
        )
    }
}
