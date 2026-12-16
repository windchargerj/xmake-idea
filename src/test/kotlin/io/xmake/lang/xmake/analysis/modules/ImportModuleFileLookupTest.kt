package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.script.modules.ImportedObjectKind

/**
 * Import lookup integration coverage for imported-module file search/provenance.
 */
class ImportModuleFileLookupTest : XMakeTestCase() {

    fun testResolvesLocalModuleFromCurrentScriptDirectory() {
        code {
            file("modules/hello1.lua", luaModule("greet", "_hidden"))

            """
            target("demo")
                on_load(function (target)
                    import("modules.hello1")
                    hello1.greet()
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("hello1")
                .resolvesTo("modules.hello1")
                .exposesApis("greet")
        }
    }

    fun testResolvesLocalModuleFromRootDir() {
        code {
            file("modules/hello3.lua", luaModule("greet"))

            """
            target("demo")
                on_load(function (target)
                    import("hello3", {rootdir = "modules"})
                    hello3.greet()
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("hello3")
                .resolvesTo("hello3")
                .exposesApis("greet")
        }
    }

    fun testResolvesLeadingDotRelativeLocalModuleFromParentDirectory() {
        code {
            file("src/sibling.lua", luaModule("ping"))

            script(
                "src/app/xmake.lua",
                """
                target("demo")
                    on_load(function (target)
                        import(".sibling")
                        sibling.ping()
                    end)
                target_end()
                """
            )
        }.imports {
            visibleModule("sibling")
                .resolvesTo(".sibling")
                .exposesApis("ping")
        }
    }

    fun testRootDirOverridesCurrentScriptDirectoryForLocalSearch() {
        code {
            file("src/hello.lua", luaModule("wrong"))
            file("src/modules/hello.lua", luaModule("right"))

            script(
                "src/xmake.lua",
                """
                target("demo")
                    on_load(function (target)
                        import("hello", {rootdir = "modules"})
                    end)
                target_end()
                """
            )
        }.imports {
            visibleModule("hello").exposesApis("right")
        }
    }

    fun testNoLocalSkipsCurrentScriptDirectoryForImportResolution() {
        code {
            file("src/json.lua", luaModule("local_only"))

            script(
                "src/xmake.lua",
                """
                target("demo")
                    on_load(function (target)
                        import("json", {nolocal = true})
                    end)
                target_end()
                """
            )
        }.imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testTreatsSingleQuotedNativeRuleAsNativeModule() {
        code {
            file(
                "native/quoted/xmake.lua",
                """
                target("quoted")
                    add_rules('module.binary')
                target_end()
                """
            )

            """
            target("demo")
                on_load(function (target)
                    import("native.quoted", {try = true})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("quoted")
                .resolvesTo("native.quoted")
                .hasKind(ImportedObjectKind.NATIVE_BINARY)
                .exposesNoApis()
        }
    }

    fun testResolvesRelativeRootDirWithParentTraversal() {
        code {
            file("outside/hello.lua", luaModule("outside"))

            script(
                "src/xmake.lua",
                """
                target("demo")
                    on_load(function (target)
                        import("hello", {rootdir = "../outside"})
                    end)
                target_end()
                """
            )
        }.imports {
            visibleModule("hello")
                .resolvesTo("hello")
                .exposesApis("outside")
        }
    }

    // ---- module directories the project adds ----

    /** xmake searches the directories `add_moduledirs` names after the directory of the script. */
    fun testResolvesAModuleFromADirectoryTheRootAdds() {
        code {
            file("vendor/pack/helper.lua", luaModule("greet"))

            """
            add_moduledirs("vendor")
            target("demo")
                on_load(function (target)
                    import("pack.helper")
                    helper.greet()
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("helper")
                .resolvesTo("pack.helper")
                .exposesApis("greet")
        }
    }

    /** `add_toolchaindirs` also searches the `modules` directory of each toolchain it lists. */
    fun testResolvesAModuleFromTheModulesOfAListedToolchainDirectory() {
        code {
            file("toolchains/mytc/modules/helper.lua", luaModule("greet"))

            """
            add_toolchaindirs("toolchains")
            target("demo")
                on_load(function (target)
                    import("helper")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("helper")
                .resolvesTo("helper")
                .exposesApis("greet")
        }
    }

    /** A module directory is relative to the file that adds it, whichever file that is. */
    fun testAModuleDirectoryAnIncludedFileAddsIsRelativeToThatFile() {
        code {
            file("sub/vendor/helper.lua", luaModule("greet"))
            file("sub/xmake.lua", "add_moduledirs(\"vendor\")")

            """
            includes("sub")
            target("demo")
                on_load(function (target)
                    import("helper")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("helper")
                .resolvesTo("helper")
                .exposesApis("greet")
        }
    }

    fun testTheScriptDirectoryIsSearchedBeforeAModuleDirectory() {
        code {
            file("helper.lua", luaModule("near"))
            file("vendor/helper.lua", luaModule("far"))

            """
            add_moduledirs("vendor")
            target("demo")
                on_load(function (target)
                    import("helper")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("helper").exposesApis("near")
        }
    }

    fun testNoLocalStillSearchesTheModuleDirectories() {
        code {
            file("helper.lua", luaModule("near"))
            file("vendor/helper.lua", luaModule("far"))

            """
            add_moduledirs("vendor")
            target("demo")
                on_load(function (target)
                    import("helper", {nolocal = true})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("helper").exposesApis("far")
        }
    }
}
