package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.script.modules.ImportedObjectKind

/**
 * Import lookup integration coverage for imported-module export resolution.
 */
class ImportModuleExportsResolutionLookupTest : XMakeTestCase() {

    fun testPrefersLocalModuleOverBuiltinModuleWithSamePath() {
        code {
            file("core/base/json.lua", luaModule("local_only"))

            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.local_only()
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("json")
                .resolvesTo("core.base.json")
                .exposesApis("local_only")
        }
    }

    fun testResolvesDirectoryModuleWithoutApis() {
        code {
            file("modules/bundle/entry.lua", luaModule("greet"))

            """
            target("demo")
                on_load(function (target)
                    import("modules.bundle")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("bundle")
                .resolvesTo("modules.bundle")
                .hasKind(ImportedObjectKind.DIRECTORY)
                .exposesNoApis()
        }
    }

    fun testResolvesNativeModuleDirectoriesWithoutApis() {
        code {
            file(
                "native/binmod/xmake.lua",
                """
                target("binmod")
                    add_rules("module.binary")
                target_end()
                """
            )
            file(
                "native/sharedmod/xmake.lua",
                """
                target("sharedmod")
                    add_rules("module.shared")
                target_end()
                """
            )

            """
            target("demo")
                on_load(function (target)
                    import("native.binmod")
                    import("native.sharedmod")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("binmod")
                .resolvesTo("native.binmod")
                .hasKind(ImportedObjectKind.NATIVE_BINARY)
                .exposesNoApis()
            visibleModule("sharedmod")
                .resolvesTo("native.sharedmod")
                .hasKind(ImportedObjectKind.NATIVE_SHARED)
                .exposesNoApis()
        }
    }

    fun testResolvesOnlyTopLevelPublicFunctionsFromLocalModule() {
        code {
            file(
                "modules/hello4.lua",
                """
                local function hidden_local()
                end

                function greet()
                    function nested_hidden()
                    end
                end

                function outer()
                end

                function module.helper()
                end

                function module:method()
                end
                """
            )

            """
            target("demo")
                on_load(function (target)
                    import("modules.hello4")
                    hello4.greet()
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("hello4").exposesApisInAnyOrder("greet", "outer")
        }
    }

    fun testResolvesTopLevelFunctionsAfterConditionalBlockFromLocalModule() {
        code {
            file(
                "modules/hello5.lua",
                """
                if is_mode("debug") then
                    function hidden_debug()
                    end
                elseif is_mode("release") then
                    function hidden_release()
                    end
                end

                function greet()
                end
                """
            )

            """
            target("demo")
                on_load(function (target)
                    import("modules.hello5")
                    hello5.greet()
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("hello5").exposesApis("greet")
        }
    }

    fun testDoesNotResolveParentInterfaceMemberFallbackAsModuleExports() {
        code {
            file(
                "modules/corepack.lua",
                """
                json = {}

                function json.encode()
                end

                function json.decode()
                end
                """
            )

            """
            target("demo")
                on_load(function (target)
                    import("modules.corepack.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            // Xmake parent fallback requires the parent module to expose the exact interface name.
            visibleName("json").isNotVisible()
        }
    }

    fun testParentFallbackOnlyProvesTopLevelPublicParentExport() {
        code {
            file("modules/corepack.lua", luaModule("json"))

            """
            target("demo")
                on_load(function (target)
                    import("modules.corepack.json")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleModule("json")
                .resolvesTo("modules.corepack.json")
                .hasKind(ImportedObjectKind.CALLABLE)
                .exposesNoApis()
        }
    }
}
