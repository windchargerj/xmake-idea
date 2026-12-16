package io.xmake.lang.xmake.ide.annotation

import com.intellij.codeInsight.daemon.impl.HighlightInfoType
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes

class XMakeDiagnosticAnnotatorTest : XMakeTestCase() {

    fun testSemanticErrorsUseKotlinStyleRedText() {
        code {
            """
            set_showmenu(true)
            unknown_api()
            """
        }.highlighting {
            onlyErrorsAt("set_showmenu", "unknown_api")
            semanticErrorAt("set_showmenu").contains("not available in description domain")
            semanticErrorAt("unknown_api").contains("Unresolved function 'unknown_api'")
            errorsAre(HighlightInfoType.WRONG_REF)
            noWarnings()
        }
    }

    /** xmake still runs the deprecated aliases of includes and warns; Kotlin renders a
     *  deprecated symbol struck through, and so does the editor here. */
    fun testDeprecatedRootApiIsStruckThrough() {
        code {
            """
            add_subdirs("sub")
            """.trimIndent()
        }.highlighting {
            onlyWarningsAt("add_subdirs")
            warningAt("add_subdirs").contains("is deprecated, please use includes() instead")
            warningsAre(HighlightInfoType.DEPRECATED)
            noErrors()
        }
    }

    fun testDeprecatedRootApiInsideATargetIsOnlyADeprecationWarning() {
        code {
            """
            target("demo")
                add_subdirs("sub")
            target_end()
            """.trimIndent()
        }.highlighting {
            onlyWarningsAt("add_subdirs")
            warningAt("add_subdirs").contains("is deprecated, please use includes() instead")
            warningsAre(HighlightInfoType.DEPRECATED)
            noErrors()
        }
    }

    fun testIncludesItselfStaysClean() {
        code {
            """
            includes("sub")
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }

    fun testLocalFunctionShadowsAnOutOfScopeApi() {
        code {
            """
            local set_showmenu = function(enabled) end
            set_showmenu(true)
            """
        }.highlighting {
            clean()
        }
    }

    fun testScriptDomainReportsDescriptionApiErrors() {
        fun assertScriptDomainApiError(source: String, apiName: String) {
            code { source.trimIndent() }.highlighting {
                onlyErrorsAt(apiName)
                semanticErrorAt(apiName).contains("API '$apiName' is not available in script domain")
                noWarnings()
            }
        }

        assertScriptDomainApiError(
            """
            target("demo")
                on_load(function(target)
                    add_files("src/*.c")
                end)
            target_end()
            """,
            apiName = "add_files",
        )
        assertScriptDomainApiError(
            """
            target("demo")
                after_build(function(target)
                    set_project("cmsis")
                end)
            target_end()
            """,
            apiName = "set_project",
        )
    }

    fun testPackageXMakeRootOnlyApiError() = code {
        """
            package("zlib")
                set_project("cmsis")
            package_end()
        """
    }.highlighting {
        onlyErrorsAt("set_project")
        semanticErrorAt("set_project").contains("not available in configuration domain (package)")
        noWarnings()
    }

    fun testPackageDescriptionBuiltinHelpersAreValid() = code {
        """
            package("zlib")
                for _, name in ipairs({"z", "lib"}) do
                    print(name)
                end
            package_end()
        """
    }.highlighting {
        clean()
    }

    fun testGlobalScopeValidApis() = code {
        """
            add_defines("DEBUG")
            set_project("myproject")
            set_policy("check.auto_ignore_flags", true)
            target("demo")
                set_kind("binary")
                add_files("src/*.c")
                set_policy("build.c++.msvc.runtime", "MD")
            target_end()
        """
    }.highlighting {
        clean()
    }

    fun testUnknownPolicyNameReportsWarning() = code {
        """
            set_policy("missing.policy", true)
        """
    }.highlighting {
        onlyWarningsAt("\"missing.policy\"")
        warningAt("\"missing.policy\"").contains("Unknown Xmake policy")
        noErrors()
    }

    fun testPolicyValueTypeIsNotInferredFromDefaultValue() = code {
        """
            set_policy("check.auto_ignore_flags", "false")
            set_policy("build.c++.msvc.runtime", true)
        """
    }.highlighting {
        clean()
    }

    fun testTargetScopeValidApis() = code {
        """
            target("demo")
                set_kind("binary")
                add_files("src/*.c")
                add_defines("DEBUG")
            target_end()
        """
    }.highlighting {
        clean()
    }

    fun testTargetWithoutArgumentsSelectsTheTargetRoot() = code {
        """
            tar<caret>get()
                set_kind("binary")
                add_defines("SHARED")
            target_end()
            set_project("demo")
            target("app")
                add_files("src/*.c")
            target_end()
        """
    }.highlighting {
        clean()
        caretHas(XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API)
    }

    fun testNonStringLiteralsDoNotSelectATargetAtTheGlobalRoot() {
        for (literal in listOf("nil", "false", "true", "1", "(-1)")) {
            code { "target($literal)\nset_project('demo')" }.highlighting {
                onlyErrorsAt("target")
                semanticErrorAt("target").contains("target() name must be a string")
                noWarnings()
            }
        }
    }

    fun testNamespaceQualifiesNumbersButCannotQualifyBooleansOrNil() {
        code {
            """
                namespace("ns")
                    target(1)
                        set_kind("binary")
                    target_end()
                namespace_end()
            """
        }.highlighting { clean() }
        for (literal in listOf("nil", "false", "true")) {
            code { "namespace('ns')\ntarget($literal)\nnamespace_end()" }.highlighting {
                onlyErrorsAt("target")
                semanticErrorAt("target").contains("target() name must be a string")
            }
        }
    }

    fun testPossibleNamespaceDoesNotProveAnInvalidTargetName() = code {
        """
            if is_plat("windows") then namespace("ns") end
            target(1)
            target_end()
            target("")
            target_end()
        """
    }.highlighting {
        clean()
    }

    fun testEmptyTargetNameReportsEntryErrorWithoutCascadingToTargetEnd() = code {
        """
            target("")
                set_kind("binary")
            target_end()
        """
    }.highlighting {
        onlyErrorsAt("target")
        semanticErrorAt("target").contains("target() name must not be empty")
        noWarnings()
    }

    fun testSingleInitialNewlineInLongBracketsStillMakesAnEmptyTargetName() = code {
        "target([=[\n]=])\nset_kind('binary')\ntarget_end()"
    }.highlighting {
        onlyErrorsAt("target")
        semanticErrorAt("target").contains("target() name must not be empty")
        noWarnings()
    }

    fun testConditionalTargetScopeAllowsTargetEnd() = code {
        """
            option("a")
            option_end()

            if is_arch("arm") then
                target("b")
                    set_languages("c11")
                target_end()
            end
        """
    }.highlighting {
        clean()
    }

    fun testConditionalTargetScopePersistsAfterBlockEnd() = code {
        """
            if is_arch("arm") then
                target("b")
                    set_languages("c11")
            end
            option_end()
            target_end()
        """
    }.highlighting {
        onlyErrorsAt("option_end", "target_end")
        noWarnings()
    }

    fun testIsolatedTargetFunctionSyntaxValidApis() = code {
        """
            target("demo", function ()
                set_kind("binary")
                add_files("src/*.c")
            end)
        """
    }.highlighting {
        clean()
    }

    fun testMismatchedDomainEndClosesCurrentScopeForTheStatementsAfterIt() = code {
        """
            target("demo")
                option_end()
                set_kind("binary")
            target_end()
        """
    }.highlighting {
        onlyErrorsAt("option_end", "target_end")
        noWarnings()
    }

    fun testNamespaceScopeAllowsNamespaceEnd() = code {
        """
            namespace("test")
                target("hello")
                    add_files("src/*.c")
                target_end()
            namespace_end()
        """
    }.highlighting {
        clean()
    }

    fun testNamespaceRootAllowsTargetSharedApis() = code {
        """
            namespace("test")
                add_defines("NS1_ROOT")
                target("hello")
                    set_kind("binary")
                target_end()
            namespace_end()
        """
    }.highlighting {
        clean()
    }

    fun testOptionScopeValidApis() = code {
        """
            option("test")
                set_default("value")
                add_deps("other")
            option_end()
        """
    }.highlighting {
        clean()
    }

    fun testPackageScopeValidApis() = code {
        """
            package("zlib")
                set_description("zlib")
            package_end()
        """
    }.highlighting {
        clean()
    }

    fun testScriptDomainImportIsAllowed() = code {
        """
            target("cmsis1")
                after_build(function (target)
                    import("core.base.json", {alias = "j"})
                    j.encode({})
                end)
            target_end()
        """
    }.highlighting {
        clean()
    }

    fun testDescriptionDomainImportReportsScriptOnlyError() = code {
        """
            import("core.base.json")
        """
    }.highlighting {
        onlyErrorsAt("import")
        errorAt("import").contains("not available in description domain")
        noWarnings()
    }

    fun testUnresolvedIdentifierIsReportedByTheAnnotator() = code {
        """
            local copy = missing_value
            missing_function()
        """
    }.highlighting {
        onlyErrorsAt("missing_value", "missing_function")
        errorAt("missing_value").contains("Unresolved variable 'missing_value'")
        errorAt("missing_function").contains("Unresolved function 'missing_function'")
        errorsAre(HighlightInfoType.WRONG_REF)
        noWarnings()
    }

    fun testGotoMissingLabelError() = code {
        """
            goto done
        """
    }.highlighting {
        onlyErrorsAt("done")
        errorAt("done").contains("not visible")
        noWarnings()
    }

    fun testGotoCannotJumpIntoLocalScope() = code {
        """
            goto do<caret>ne
            local value = 1
            ::done::
            print(value)
        """
    }.highlighting {
        onlyErrorsAt("done")
        caretHasError()
        semanticErrorAt("done").contains("jumps into the domain of local 'value'")
        noWarnings()
    }

    fun testGotoCannotSeeOuterLabelAcrossFunctionBoundary() = code {
        """
            ::done::
            local function worker()
                goto do<caret>ne
            end
        """
    }.highlighting {
        onlyErrorsAt("done")
        caretHasError()
        semanticErrorAt("done").contains("not visible")
        noWarnings()
    }

    fun testNestedLabelCannotShadowVisibleOuterLabel() = code {
        """
            ::done::
            do
                ::do<caret>ne::
            end
        """
    }.highlighting {
        onlyErrorsAt("done")
        caretHasError()
        semanticErrorAt("done").contains("conflicts")
        noWarnings()
    }

    fun testDiagnosticErrorSuppressesSemanticHighlighting() {
        code {
            """
                target("demo")
                    after_build(function(target)
                        add_fi<caret>les("src/*.c")
                    end)
                target_end()
            """
        }.highlighting {
            onlyErrorsAt("add_files")
            semanticErrorAt("add_files").contains("not available in script domain")
            noWarnings()
            caretHasError()
            caretDoesNotHave(
                XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL,
                XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL
            )
        }
    }

    fun testFunctionRunsInTheScopeWhereItIsCalled() {
        fun assertClean(source: String) {
            code { source.trimIndent() }.highlighting { clean() }
        }

        assertClean(
            """
            target("demo", function ()
                local function apply_common()
                    set_kind("binary")
                    set_warnings("all")
                end
                apply_common()
            end)
            """
        )
        assertClean(
            """
            local function apply_common()
                set_kind("binary")
            end
            target("demo", function ()
                apply_common()
            end)
            """
        )
        assertClean(
            """
            local configure = function ()
                set_kind("binary")
            end
            target("demo", configure)
            """
        )
        assertClean(
            """
            function apply_at_root()
                add_requires("zlib")
            end
            apply_at_root()
            """
        )
    }

    fun testFunctionRejectsTheApiOutsideTheScopesItIsCalledIn() {
        code {
            """
            target("demo", function ()
                local function apply_common()
                    set_showmenu(true)
                end
                apply_common()
            end)
            """
        }.highlighting {
            onlyErrorsAt("set_showmenu")
            errorAt("set_showmenu").contains("not available in configuration domain (target)")
            noWarnings()
        }
    }

    fun testFunctionCalledFromSeveralScopesAcceptsTheApiOfAnyOfThem() {
        code {
            """
            local function configure()
                set_showmenu(true)
            end
            option("fast", function ()
                configure()
            end)
            rule("strip", function ()
                configure()
            end)
            """
        }.highlighting {
            clean()
        }
    }

    fun testFunctionCalledOnlyFromScopesWithoutTheApiReportsIt() {
        code {
            """
            local function configure()
                set_showmenu(true)
            end
            rule("strip", function ()
                configure()
            end)
            toolchain("clang", function ()
                configure()
            end)
            """
        }.highlighting {
            onlyErrorsAt("set_showmenu")
            noWarnings()
        }
    }

    fun testFunctionWithoutAKnownCallerReportsNoScopeError() {
        code {
            """
            local handlers = {}
            function handlers.configure()
                set_showmenu(true)
            end
            """
        }.highlighting {
            clean()
        }
    }

    fun testGlobalFunctionCalledInsideAScopeReportsTheRootOnlyApi() {
        code {
            """
            function apply_requires()
                add_requires("zlib")
            end
            target("demo", function ()
                apply_requires()
            end)
            """
        }.highlighting {
            onlyErrorsAt("add_requires")
            errorAt("add_requires").contains("not available in configuration domain (target)")
            noWarnings()
        }
    }

    fun testFunctionCalledFromAScriptRunsInTheScriptDomain() {
        code {
            """
            local function add_sources()
                add_files("src/*.c")
            end
            target("demo", function ()
                on_load(function (target)
                    add_sources()
                end)
            end)
            """
        }.highlighting {
            onlyErrorsAt("add_files")
            errorAt("add_files").contains("not available in script domain")
            noWarnings()
        }
    }

    fun testScopeTableReportsAKeyNoApiOfTheScopeAnswers() {
        code {
            """
            option("fast", {shwomenu = true})
            """
        }.highlighting {
            onlyErrorsAt("shwomenu")
            errorAt("shwomenu").contains("""unknown shwomenu for option("fast")""")
            noWarnings()
        }
    }

    fun testScopeTableReportsTheApiOfAnotherScope() {
        code {
            """
            target("demo", {showmenu = true})
            """
        }.highlighting {
            onlyErrorsAt("showmenu")
            errorAt("showmenu").contains("""unknown showmenu for target("demo")""")
            noWarnings()
        }
    }

    fun testScopeTableAcceptsEveryKeyXmakeReads() {
        code {
            """
            option("fast", {showmenu = true, default = true, description = "fast build"})
            target("demo", {kind = "shared", files = {"src/*.c"}, build = function () end, on_load = function () end})
            """
        }.highlighting {
            clean()
        }
    }
}
