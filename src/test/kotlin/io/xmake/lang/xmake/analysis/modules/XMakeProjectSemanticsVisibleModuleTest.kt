package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi

/**
 * Doc-backed module lookup coverage for xmake imports.
 *
 * This suite keeps only import forms and resolvable module paths that are directly
 * described in xmake documentation, such as direct imports, aliases, and root
 * module imports like `import("core")`.
 */
class XMakeProjectSemanticsVisibleModuleTest : XMakeTestCase() {

    fun testDoesNotTreatUnimportedExtensionModuleAsVisible() {
        code {
            """
            target("demo")
                on_load(function (target)
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val api = project.xmakeApi

            assertFalse(api.isVisibleModule("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertFalse(api.isVisibleModulePath("core.base", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
        }
    }

    fun testTreatsImportedExtensionModuleShortNameAsVisible() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val api = project.xmakeApi

            assertEquals("core.base.json", api.resolveVisibleModulePath("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(api.isVisibleModule("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
        }
    }

    fun testTreatsImportedAliasAsVisible() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "j"})
                    j.encode({})
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val api = project.xmakeApi

            assertEquals("core.base.json", api.resolveVisibleModulePath("j", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(api.isVisibleModule("j", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
        }
    }

    fun testTreatsAnInheritedModuleAsVisibleUnderSuperOnly() {
        listOf(
            """import("core.base.json", {inherit = true})""",
            """inherit("core.base.json")""",
        ).forEach { importStatement ->
            code {
                """
                target("demo")
                    on_load(function (target)
                        $importStatement
                        _super.encode({})
                    end)
                target_end()
                """.trimIndent()
            }.editor {
                val api = project.xmakeApi

                assertEquals("core.base.json", api.resolveVisibleModulePath("_super", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
                assertTrue(api.isVisibleModule("_super", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
                assertNull(api.resolveVisibleModulePath("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
                assertFalse(api.isVisibleModule("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
                assertTrue(api.visibleModuleFunctions("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile).isEmpty())
            }
        }
    }

    fun testTreatsImportedRootModuleSubpathAsVisible() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core")
                    core.base.json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val api = project.xmakeApi

            assertEquals(
                "core.base.json",
                api.resolveVisibleModulePath("core.base.json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile)
            )
            assertTrue(api.isVisibleModulePath("core.base", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
        }
    }

    fun testTreatsImportedLocalModuleAsVisibleAndUsesLocalFunctions() {
        code {
            file("modules/hello1.lua", luaModule("greet"))

            """
            target("demo")
                on_load(function (target)
                    import("modules.hello1")
                    hello1.greet()
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val api = project.xmakeApi

            assertEquals("modules.hello1", api.resolveVisibleModulePath("hello1", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(api.isVisibleModule("hello1", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertEquals(
                listOf("greet"),
                api.visibleModuleFunctions("hello1", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile).map { it.name },
            )
        }
    }

    fun testTreatsRootDirImportedLocalModuleAsVisible() {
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
        }.editor {
            val api = project.xmakeApi

            assertEquals("hello3", api.resolveVisibleModulePath("hello3", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(api.isVisibleModule("hello3", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
        }
    }

    fun testAliasRootDirImportDoesNotExposeOriginalModulePathAsVisible() {
        code {
            file("modules/hello4.lua", luaModule("greet"))

            """
            target("demo")
                on_load(function (target)
                    import("hello4", {rootdir = "modules", alias = "h"})
                    h.greet()
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val api = project.xmakeApi

            assertEquals("hello4", api.resolveVisibleModulePath("h", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertNull(api.resolveVisibleModulePath("hello4", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertFalse(api.isVisibleModule("hello4", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(api.visibleModuleFunctions("hello4", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile).isEmpty())
            assertTrue(api.visibleChildModulesForReceiver("hello4", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile).isEmpty())
        }
    }
}
