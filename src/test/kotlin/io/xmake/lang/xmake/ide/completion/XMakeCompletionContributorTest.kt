package io.xmake.lang.xmake.ide.completion

import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.IdeCodeBuilder
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyDefinition
import io.xmake.lang.xmake.catalog.policy.XMakePolicyName
import io.xmake.lang.xmake.catalog.policy.XMakePolicyValueSchema
import io.xmake.lang.xmake.catalog.policy.XMakeRuntimePolicyFacts
import io.xmake.lang.xmake.ide.completion.candidates.XMakePolicyCompletionSource
import io.xmake.lang.xmake.ide.completion.insert.XMakeCompletionEditorInsertionTest

/**
 * Spec-sensitive integration tests for xmake.lua completion.
 *
 * This suite only keeps expectations that are intended to remain valid as the
 * xmake-aligned completion baseline during refactors and TDD.
 *
 * Editor behavior and isolation behavior live in
 * [XMakeCompletionEditorBehaviorTest].
 *
 * Insertion behavior lives in [XMakeCompletionEditorInsertionTest].
 *
 * Domain model:
 * - Description domain uses set_xxx/add_xxx style configuration APIs.
 * - Script domain is inside function bodies passed to on_xxx/before_xxx/after_xxx hooks.
 *
 * Availability rules:
 * - Root description APIs and structural entry functions are available from the description domain.
 * - Target APIs are also valid at description roots as tree-scoped defaults for later targets.
 * - Option/Rule/Package/Toolchain APIs stay within their own configuration domains.
 * - Description builtin helper/query APIs are visible throughout the description domain.
 * - Project root mutators such as add_requires stay at the description root.
 *
 * Analysis-assisted aliasing and verified receiver/member cases live in
 * [XMakeCompletionContextIntegrationTest].
 */
class XMakeCompletionContributorTest : XMakeTestCase() {

    // Description domain
    fun testDescriptionDomainBuiltins() {
        code { "<caret>" }.completion {
            shows(
                // Global builtins
                "add_moduledirs", "add_packagedirs", "add_platformdirs", "add_plugindirs", "add_repositories",
                "add_requireconfs", "add_requires", "add_toolchaindirs",
                "format", "get_config", "getenv", "has_config", "has_package", "includes", "ipairs",
                "is_arch", "is_config", "is_cross", "is_host", "is_kind", "is_mode", "is_os", "is_plat", "is_subhost",
                "pairs", "print", "printf",
                "set_allowedarchs", "set_allowedmodes", "set_allowedplats", "set_config", "set_defaultarchs",
                "set_defaultmode", "set_defaultplat", "set_description", "set_policy", "set_project", "set_xmakever",
                // Target defaults valid from the root description scope
                "add_defines", "add_files", "add_includedirs", "on_load", "before_build", "after_build",
                "tonumber", "tostring", "type", "unpack",
                // Lua keywords
                "function", "local", "if", "for", "while", "return",
                // Global-visible modules
                "hash", "linuxos", "macos", "math", "os", "path", "string", "table", "winos", "xmake",
                // Domain entry functions
                "namespace", "target", "option", "rule", "package", "toolchain", "task"
            )
            hides(
                "assert", "catch", "cprint", "cprintf",
                "coroutine", "debug", "io", "utils",
                "target_end", "option_end", "rule_end",
                "set_showmenu", "set_urls", "set_bindir",
                "on_fetch", "on_check"
            )
        }
    }

    fun testDescriptionDomainModules() {
        code { "math.<caret>" }.completion {
            shows(
                "abs", "acos", "asin", "atan", "ceil", "cos", "deg",
                "exp", "floor", "fmod", "frexp", "isinf", "isint", "isnan", "ldexp", "log",
                "max", "min", "modf", "rad", "random", "randomseed", "sin",
                "sqrt", "tan", "tointeger", "type", "ult"
            )
            hides(
                // Global builtins
                "add_moduledirs", "add_packagedirs", "add_platformdirs", "add_plugindirs", "add_repositories",
                "add_requireconfs", "add_requires", "add_toolchaindirs",
                "format", "get_config", "getenv", "has_config", "has_package", "includes", "ipairs",
                "is_arch", "is_config", "is_cross", "is_host", "is_kind", "is_mode", "is_os", "is_plat", "is_subhost",
                "pairs", "print", "printf",
                "set_allowedarchs", "set_allowedmodes", "set_allowedplats", "set_config", "set_defaultarchs",
                "set_defaultmode", "set_defaultplat", "set_description", "set_project", "set_xmakever",
                "tonumber", "tostring", "unpack",
                // Domain entry functions
                "target", "option", "rule", "package", "toolchain", "task",
                // Other modules
                "hash", "os", "path", "string", "table", "winos", "xmake",
            )
        }

        code { "os.<caret>" }.completion {
            shows(
                "arch", "cpuinfo", "curdir", "date", "default_njob", "dirs", "exists", "filedirs", "files",
                "filesize", "getenv", "host", "isdir", "isfile", "mclock", "mtime", "programdir",
                "programfile", "projectdir", "projectfile", "scriptdir", "subarch", "subhost", "term", "time", "tmpdir"
            )
            hides("cp", "rm", "mv", "exec", "run", "setenv")
        }
    }

    fun testDescriptionDomainPrefixFiltering() {
        code { "se<caret>" }.completion {
            shows("set_project", "set_description", "set_xmakever")
            hides("add_files", "print", "target", "math")
        }

        code { "math.s<caret>" }.completion {
            shows("sin", "sqrt")
        }
    }

    // Configuration domain
    fun testConfigurationDomainTargetApis() {
        code {
            """
            target("test")
                <caret>
            """.trimIndent()
        }.completion {
            shows(
                "add_arflags", "add_asflags", "add_cflags", "add_cleanfiles", "add_configfiles",
                "add_cuflags", "add_cugencodes", "add_culdflags", "add_cxflags", "add_cxxflags",
                "add_dcflags", "add_defines", "add_deps", "add_extrafiles", "add_fcflags",
                "add_filegroups", "add_files", "add_forceincludes", "add_frameworkdirs", "add_frameworks",
                "add_gcflags", "add_headerfiles", "add_imports", "add_includedirs", "add_installfiles",
                "add_kcflags", "add_languages", "add_ldflags", "add_linkdirs", "add_linkgroups",
                "add_linkorders", "add_links", "add_mflags", "add_mrcflags", "add_mxflags",
                "add_mxxflags", "add_ncflags", "add_options", "add_packages", "add_pcflags",
                "add_rcflags", "add_rpathdirs", "add_rules", "add_runenvs", "add_scflags",
                "add_shflags", "add_sysincludedirs", "add_syslinks", "add_tests", "add_toolchains",
                "add_undefines", "add_values", "add_vectorexts", "add_zcflags", "after_build",
                "after_build_file", "after_build_files", "after_buildcmd", "after_buildcmd_file",
                "after_buildcmd_files", "after_clean", "after_config", "after_install", "after_installcmd",
                "after_link", "after_linkcmd", "after_load", "after_package", "after_prepare",
                "after_prepare_file", "after_prepare_files", "after_preparecmd", "after_preparecmd_file",
                "after_preparecmd_files", "after_run", "after_test", "after_uninstall", "after_uninstallcmd",
                "before_build", "before_build_file", "before_build_files", "before_buildcmd",
                "before_buildcmd_file", "before_buildcmd_files", "before_clean", "before_config",
                "before_install", "before_installcmd", "before_link", "before_linkcmd", "before_package",
                "before_prepare", "before_prepare_file", "before_prepare_files", "before_preparecmd",
                "before_preparecmd_file", "before_preparecmd_files", "before_run", "before_test",
                "before_uninstall", "before_uninstallcmd", "del_files", "on_build", "on_build_file",
                "on_build_files", "on_buildcmd", "on_buildcmd_file", "on_buildcmd_files", "on_clean",
                "on_config", "on_install", "on_installcmd", "on_link", "on_linkcmd", "on_load",
                "on_package", "on_prepare", "on_prepare_file", "on_prepare_files", "on_preparecmd",
                "on_preparecmd_file", "on_preparecmd_files", "on_run", "on_test", "on_uninstall",
                "on_uninstallcmd", "remove_configfiles", "remove_extrafiles", "remove_files",
                "remove_headerfiles", "remove_installfiles", "set_arch", "set_autogendir", "set_basename",
                "set_configdir", "set_configvar", "set_default", "set_dependir", "set_enabled",
                "set_encodings", "set_exceptions", "set_extension", "set_filename", "set_fpmodels",
                "set_group", "set_installdir", "set_kind", "set_languages", "set_license",
                "set_objectdir", "set_optimize", "set_options", "set_pcheader", "set_pcxxheader",
                "set_plat", "set_pmheader", "set_pmxxheader", "set_policy", "set_prefixdir",
                "set_prefixname", "set_rules", "set_runargs", "set_rundir", "set_runenv",
                "set_runtimes", "set_strip", "set_suffixname", "set_symbols", "set_targetdir",
                "set_toolchains", "set_toolset", "set_values", "set_version", "set_warnings"
            )
            hides("set_showmenu")
        }
    }

    fun testConfigurationDomainTargetDescriptionBuiltins() {
        code {
            """
            target("test")
                <caret>
            """.trimIndent()
        }.completion {
            shows(
                "format", "get_config", "getenv", "has_config", "has_package", "ipairs",
                "is_arch", "is_config", "is_cross", "is_host", "is_kind", "is_mode", "is_os", "is_plat", "is_subhost",
                "pairs", "print", "printf", "tonumber", "tostring", "type", "unpack",
                "includes", "set_xmakever", "add_moduledirs", "add_platformdirs", "add_plugindirs", "add_toolchaindirs"
            )
            hides(
                "set_project", "set_description", "set_config", "set_allowedarchs", "set_allowedmodes", "set_allowedplats",
                "set_defaultarchs", "set_defaultmode", "set_defaultplat",
                "add_packagedirs", "add_repositories", "add_requireconfs", "add_requires"
            )
        }
    }

    fun testConfigurationDomainTargetTransitionsOfferOnlyMatchingEnd() {
        fun assertTargetTransitionCompletion(source: String) {
            code { source.trimIndent() }.completion {
                shows("target_end")
                hides("target", "option", "rule", "package", "toolchain", "task")
                hides("option_end", "rule_end", "package_end", "toolchain_end", "task_end")
            }
        }

        assertTargetTransitionCompletion(
            """
            target("test")
                <caret>
            """
        )
        assertTargetTransitionCompletion(
            """
            if is_arch("arm") then
                target("test")
                    <caret>
                target_end()
            end
            """
        )
    }

    fun testConditionalTargetOffersBothTargetAndRootCompletionsAfterBlockEnd() {
        code {
            """
            if is_arch("arm") then
                target("test")
                    set_kind("binary")
            end
                <caret>
            target_end()
            """.trimIndent()
        }.completion {
            // Target defaults are also legal at the root. The end and root-only APIs distinguish the paths.
            shows("add_defines", "add_files", "set_kind")
            shows("target_end", "set_project", "add_requires")
            hides("namespace_end", "option_end")
        }
    }

    fun testAlwaysTakenTargetBranchOffersOnlyTheTargetEnd() {
        code {
            """
            if true then target("test") end
            <caret>
            target_end()
            """.trimIndent()
        }.completion {
            shows("set_kind", "target_end")
            hides("set_project", "add_requires", "namespace_end")
        }
    }

    fun testSkippedTargetBranchKeepsRootCompletionsWithoutTargetEnd() {
        code {
            """
            if false then target("test") end
            <caret>
            """.trimIndent()
        }.completion {
            shows("set_kind", "set_project", "add_requires")
            hides("target_end", "namespace_end")
        }
    }

    fun testIsolatedTargetFunctionSyntaxUsesDomainCompletion() {
        code {
            """
            target("test", function ()
                <caret>
            end)
            """.trimIndent()
        }.completion {
            shows("set_kind", "add_files", "add_defines", "after_build")
            hides("import", "try")
        }
    }

    fun testNamespaceCompletionKeepsDescriptionStructure() {
        fun assertNamespaceCompletion(source: String, expectsNestedNamespace: Boolean = false) {
            code { source.trimIndent() }.completion {
                shows("target", "option", "package", "namespace_end", "add_requires", "set_project")
                shows("add_defines", "add_files", "on_load")
                if (expectsNestedNamespace) {
                    shows("namespace")
                }
                hides("target_end", "option_end", "package_end", "rule_end", "on_check", "on_fetch")
            }
        }

        assertNamespaceCompletion(
            """
            namespace("test")
                <caret>
            namespace_end()
            """
        )
        assertNamespaceCompletion(
            """
            namespace("outer")
                namespace("inner")
                    <caret>
                namespace_end()
            namespace_end()
            """,
            expectsNestedNamespace = true,
        )
        assertNamespaceCompletion(
            """
            local ns = "dynamic"
            namespace(ns)
                <caret>
            namespace_end()
            """,
            expectsNestedNamespace = true,
        )
    }

    fun testConfigurationDomainPackageExposesDescriptionBuiltinHelpers() {
        code {
            """
            package("test")
                <caret>
            """.trimIndent()
        }.completion {
            shows(
                "add_imports", "set_description", "on_load", "package_end",
                "format", "get_config", "getenv", "has_config", "has_package", "ipairs",
                "is_arch", "is_config", "is_cross", "is_host", "is_kind", "is_mode", "is_os", "is_plat", "is_subhost",
                "pairs", "print", "printf", "tonumber", "tostring", "type", "unpack",
                "includes", "set_xmakever", "add_moduledirs", "add_platformdirs", "add_plugindirs", "add_toolchaindirs"
            )
            hides(
                "add_packagedirs", "add_repositories", "add_requireconfs", "add_requires",
                "set_allowedarchs", "set_allowedmodes", "set_allowedplats", "set_config",
                "set_defaultarchs", "set_defaultmode", "set_defaultplat", "set_project",
                "add_cfuncs", "add_cincludes", "add_csnippets", "add_ctypes",
                "add_cxxfuncs", "add_cxxincludes", "add_cxxsnippets", "add_cxxtypes",
                "add_features", "after_check", "before_check", "set_category", "set_showmenu"
            )
        }
    }

    fun testPackageScopeDoesNotExposeUndeclaredInstallcmdApisWhenMissingFromExportedApiJson() {
        code {
            """
            package("test")
                on_installc<caret>
            """.trimIndent()
        }.completion {
            hides(
                "on_installcmd",
                "before_installcmd",
                "after_installcmd",
                "before_uninstallcmd",
                "after_uninstallcmd"
            )
        }
    }

    fun testConfigurationDomainOptionApis() {
        code {
            """
            option("demo")
                <caret>
            option("demo")
            """.trimIndent()
        }.completion {
            shows("set_default", "set_description", "set_showmenu", "add_cfuncs", "add_features", "before_check", "on_check", "after_check")
            hides("set_project", "add_requires", "set_urls", "on_install", "set_bindir")
        }
    }

    // Script domain
    fun testScriptDomainBuiltins() {
        code {
            targetHook("test", body = "<caret>")
        }.completion {
            shows(
                "assert", "catch", "cprint", "cprintf", "dprint", "dprintf", "finally", "find_package", "find_packages", "format",
                "get_config", "has_config", "has_package", "import", "inherit", "ipairs", "irpairs", "is_arch", "is_config", "is_host",
                "is_mode", "is_plat", "is_subhost", "pairs", "print", "printf", "raise", "todisplay", "tonumber", "tostring", "try",
                "type", "unpack", "val", "vformat", "vprint", "vprintf", "wprint",
                "function", "local", "if", "for", "while", "return", "end"
            )
            hides("add_files", "set_kind", "add_defines")
        }
    }

    fun testLuaKeywordPrefixFiltering() {
        code { "f<caret>" }.completion {
            shows("function", "for", "false")
            hides("target", "on_build")
        }

        code { "lo<caret>" }.completion {
            shows("local")
            hides("target")
        }

        code {
            targetHook("test", body = "e<caret>")
        }.completion {
            shows("end", "else", "elseif")
            hides("enabled", "encode")
        }
    }

    fun testScriptDomainOsModule() {
        code {
            targetHook("test", body = "os.<caret>")
        }.completion {
            shows(
                "addenv", "addenvp", "addenvs", "arch", "args", "argv", "atexit", "cd", "cp", "cpuinfo",
                "curdir", "date", "default_njob", "dirs", "emptydir", "exec", "execv", "exists", "exit",
                "features", "filedirs", "files", "filesize", "fscase", "getenv", "getenvs", "getpid",
                "getwinsize", "host", "iorun", "iorunv", "is_arch", "is_host", "is_subarch", "is_subhost",
                "isdir", "isexec", "isfile", "islink", "isroot", "joinenvs", "ln", "match", "mclock",
                "meminfo", "mkdir", "mtime", "mv", "nuldev", "pbcopy", "pbpaste", "programdir", "programfile",
                "projectdir", "projectfile", "raise", "readlink", "rm", "rmdir", "run", "runv", "scriptdir",
                "setenv", "setenvp", "setenvs", "shell", "sleep", "strerror", "subarch", "subhost", "syserror",
                "term", "time", "tmpdir", "tmpfile", "touch", "trycp", "trymv", "tryrm", "vcp", "vexec",
                "vexecv", "workingdir", "xmakever"
            )
        }
    }

    // Script domain: imports and hook objects
    fun testScriptDomainExtensionModules() {
        code {
            targetHook(
                "test",
                body = """
                import("core.base.json")
                json.<caret>
                """,
            )
        }.completion {
            shows("decode", "encode", "is_marked_as_array", "loadfile", "mark_as_array", "savefile")
            hides("join", "add", "targetfile")
        }

        code {
            targetHook(
                "test",
                body = """
                import("core.base.json", {inherit = true})
                <caret>
                """,
            )
        }.completion {
            shows("decode", "encode", "loadfile", "savefile", "_super")
            hides("json")
        }

        code {
            targetHook(
                "test",
                body = """
                inherit("core.base.json")
                <caret>
                """,
            )
        }.completion {
            shows("decode", "encode", "loadfile", "savefile", "_super")
            hides("json")
        }

        code {
            targetHook("test", body = "core.base.<caret>")
        }.completion {
            hides("base64", "bit", "global", "json", "option", "process", "semver", "task")
        }

        code {
            targetHook("test", body = "json.<caret>")
        }.completion {
            hides("decode", "encode")
        }

        code {
            targetBlock(
                "test",
                body = """
                add_imports("core.base.json")
                on_load(function (target)
                    json.<caret>
                end)
                """,
            )
        }.completion {
            shows("decode", "encode", "loadfile", "savefile")
            hides("join", "add", "targetfile")
        }
    }

    fun testScriptDomainHashsetExtensionModule() {
        code {
            targetHook(
                "test",
                body = """
                import("core.base.hashset")
                hashset.<caret>
                """,
            )
        }.completion {
            shows("clear", "from", "has", "new", "of", "to_array")
            hides("decode", "encode", "loadfile", "savefile")
        }
    }

    fun testScriptDomainRootDirImportedLocalModules() {
        code {
            file(
                "modules/hello3.lua",
                """
                function greet()
                end
                """,
            )
            targetHook(
                "test",
                body = """
                import("hello3", {rootdir = "modules"})
                hello3.<caret>
                """,
            )
        }.completion {
            shows("greet")
            hides("decode", "encode", "join")
        }
    }

    fun testScriptDomainAliasRootDirDoesNotCompleteHiddenOriginalModule() {
        code {
            file(
                "modules/hello4.lua",
                """
                function greet()
                end
                """,
            )
            targetHook(
                "test",
                body = """
                import("hello4", {rootdir = "modules", alias = "h"})
                hello4.<caret>
                """,
            )
        }.completion {
            hides("greet")
        }
    }

    fun testScriptDomainLocalImportCaptureDynamicLocalModuleMembers() {
        fun assertDynamicLocalModuleCompletion(
            moduleFile: String,
            moduleSource: String,
            body: String,
            expectedMembers: List<String>,
        ) {
            code {
                file(moduleFile, moduleSource.trimIndent())
                targetHook("test", body = body)
            }.completion {
                shows(*expectedMembers.toTypedArray())
                hides("decode", "encode", "join")
            }
        }

        assertDynamicLocalModuleCompletion(
            moduleFile = "modules/dynamic.lua",
            moduleSource = """
            function known()
            end

            missing = make_missing()
            """,
            body = """
            local d = import("modules.dynamic")
            d.<caret>
            """,
            expectedMembers = listOf("known"),
        )
        assertDynamicLocalModuleCompletion(
            moduleFile = "modules/dynamic_prefix.lua",
            moduleSource = """
            function known()
            end

            function knock()
            end

            missing = make_missing()
            """,
            body = """
            local d = import("modules.dynamic_prefix")
            d.kn<caret>
            """,
            expectedMembers = listOf("known", "knock"),
        )
    }

    fun testScriptDomainCompletesVerifiedHookReceiverObjects() {
        code {
            targetHook("test", body = "target:<caret>")
        }.completion {
            shows("add", "get", "set", "name", "kind", "targetfile")
            hides("path", "json", "math", "add_files")
        }

        code {
            optionHook(body = "opt:<caret>")
        }.completion {
            shows("enabled", "enable", "get", "set", "add", "dep")
            hides("join", "targetfile", "add_files")
        }

        code {
            packageHook("zlib", body = "pkg:<caret>")
        }.completion {
            shows("installdir", "config", "add", "set", "dep", "version")
            hides("join", "enabled", "add_files")
        }

        code {
            toolchainHook(body = "tc:<caret>")
        }.completion {
            shows("load_cross_toolchain", "add", "set", "is_arch")
            hides("join", "enabled", "add_files")
        }
    }

    fun testScriptDomainMemberPrefixCompletesVerifiedHookReceiver() {
        code {
            targetHook("test", body = "target:na<caret>")
        }.completion {
            shows("name")
            hides("kind", "set", "join")
        }
    }

    fun testScriptDomainTopLevelOffersBuiltinModulesButNotUnimportedModules() {
        code {
            targetHook("test", body = "<caret>")
        }.completion {
            shows("os", "path", "io")
            hides("json", "semver", "process")
        }
    }

    fun testImportedReceiverNamesFollowCurrentScriptDomain() {
        code {
            targetHook(
                "test",
                body = """
                import("core.base.json")
                <caret>
                """,
            )
        }.completion {
            shows("json")
            hides("semver", "_super")
        }

        code {
            targetBlock(
                "test",
                body = """
                add_imports("core.base.json")
                on_load(function (target)
                    <caret>
                end)
                """,
            )
        }.completion {
            shows("json")
            hides("semver", "_super")
        }

        code {
            targetBlock(
                "test",
                body = """
                add_imports("core.base.json")
                <caret>
                on_load(function (target)
                end)
                """,
            )
        }.completion {
            hides("json")
        }

        code {
            targetBlock(
                "test",
                body = """
                on_load(function (target)
                    import("core.base.json")
                end)
                on_config(function (target)
                    <caret>
                end)
                """,
            )
        }.completion {
            hides("json")
        }
    }

    // Import path
    fun testImportPathLikeCallsSuggestCoreModuleSegments() {
        assertCoreImportPathCompletion { targetHook("test", body = """import("core.<caret>")""") }
        assertCoreImportPathCompletion { targetHook("test", body = """inherit("core.<caret>")""") }
        assertCoreImportPathCompletion { targetBlock("test", body = """add_imports("core.<caret>")""") }
        assertCoreImportPathCompletion { targetBlock("test", body = """add_imports("core.base.json", "core.<caret>")""") }
        assertCoreImportPathCompletion { targetBlock("test", body = """add_imports({"core.<caret>"})""") }

        code {
            targetHook("test", body = """import("core.base.missing.<caret>")""")
        }.completion {
            hides("base", "package", "project", "tool")
        }
    }

    fun testSetPolicyNameCompletion() {
        code {
            """
            set_policy("c<caret>")
            """.trimIndent()
        }.completion {
            shows("check.auto_ignore_flags", "compatibility.version")
            hides("build.c++.msvc.runtime", "core")
        }

        code {
            targetBlock("test", body = """set_policy("c<caret>")""")
        }.completion {
            shows("check.auto_ignore_flags", "compatibility.version")
            hides("build.c++.msvc.runtime", "core")
        }
    }

    fun testUnavailableAndReadyEmptyPolicyCatalogsProduceNoPolicyCompletions() {
        replacePolicySource(FakeXMakeCatalogSource())
        assertTrue(XMakePolicyCompletionSource.policyNameCompletions(project, "").isEmpty())

        replacePolicySource(readyPolicySource())
        assertTrue(XMakePolicyCompletionSource.policyNameCompletions(project, "").isEmpty())
    }

    fun testPolicyCompletionProjectsNames() {
        val source = readyPolicySource("dup.policy", "", "alpha.policy", "Beta.policy", "dup.policy")
        replacePolicySource(source)

        val expected = listOf("Beta.policy", "alpha.policy", "dup.policy")
        assertEquals(
            expected,
            XMakePolicyCompletionSource.policyNameCompletions(project, "").map { candidate -> candidate.name },
        )

    }

    fun testPolicyCompletionObservesChangedReadyCatalogFromSameSource() {
        val source = readyPolicySource("old.policy")
        replacePolicySource(source)
        assertEquals(
            listOf("old.policy"),
            XMakePolicyCompletionSource.policyNameCompletions(project, "").map { candidate -> candidate.name },
        )

        source.publishPolicy(policyCatalog("new.policy"))

        assertEquals(
            listOf("new.policy"),
            XMakePolicyCompletionSource.policyNameCompletions(project, "").map { candidate -> candidate.name },
        )
    }

    fun testShadowedOrMemberImportPathLikeCallsDoNotSuggestModules() {
        code {
            targetHook(
                "test",
                body = """
                local function import()
                end
                import("core.<caret>")
                """,
            )
        }.completion {
            hides("base")
        }

        code {
            targetHook(
                "test",
                body = """
                local import = function()
                end
                import("core.<caret>")
                """,
            )
        }.completion {
            hides("base")
        }

        code {
            targetBlock(
                "test",
                body = """
                local add_imports = function()
                end
                add_imports("core.<caret>")
                """,
            )
        }.completion {
            hides("base")
        }

        code {
            targetHook("test", body = """import.helper("core.<caret>")""")
        }.completion {
            hides("base")
        }
    }

    private fun readyPolicySource(vararg names: String): FakeXMakeCatalogSource =
        FakeXMakeCatalogSource().apply {
            publishPolicy(policyCatalog(*names))
        }

    private fun policyCatalog(vararg names: String): XMakePolicyCatalog =
        XMakePolicyCatalog.from(
            XMakeRuntimePolicyFacts(
                names.mapIndexed { index, name ->
                    XMakePolicyDefinition(
                        name = XMakePolicyName(name),
                        description = "definition-$index",
                        valueSchema = XMakePolicyValueSchema.Unknown,
                    )
                },
            ),
        )

    private fun replacePolicySource(source: FakeXMakeCatalogSource) {
        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            source,
            testRootDisposable,
        )
    }

    private fun assertCoreImportPathCompletion(source: IdeCodeBuilder.() -> String) {
        code(source).completion {
            shows("base", "cache", "compress", "language", "package", "platform", "project", "sandbox", "theme", "tool", "ui")
            hides("json", "global", "options")
        }
    }

}
