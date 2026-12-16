package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis

/**
 * Doc-backed module lookup coverage for xmake imports.
 *
 * This suite keeps only import forms and resolvable module paths that are directly
 * described in xmake documentation, such as direct imports, aliases, and root
 * module imports like `import("core")`.
 */
class ProjectModuleVisibilityTest : XMakeTestCase() {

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
            val modules = project.xmakeAnalysis.modules

            assertFalse(modules.isVisible("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertFalse(modules.isVisiblePath("core.base", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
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
            val modules = project.xmakeAnalysis.modules

            assertEquals("core.base.json", modules.resolvePath("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(modules.isVisible("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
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
            val modules = project.xmakeAnalysis.modules

            assertEquals("core.base.json", modules.resolvePath("j", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(modules.isVisible("j", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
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
                val modules = project.xmakeAnalysis.modules

                assertEquals("core.base.json", modules.resolvePath("_super", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
                assertTrue(modules.isVisible("_super", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
                assertNull(modules.resolvePath("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
                assertFalse(modules.isVisible("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
                assertTrue(modules.visibleFunctions("json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile).isEmpty())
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
            val modules = project.xmakeAnalysis.modules

            assertEquals(
                "core.base.json",
                modules.resolvePath("core.base.json", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile)
            )
            assertTrue(modules.isVisiblePath("core.base", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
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
            val modules = project.xmakeAnalysis.modules

            assertEquals("modules.hello1", modules.resolvePath("hello1", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(modules.isVisible("hello1", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertEquals(
                listOf("greet"),
                modules.visibleFunctions("hello1", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile).map { it.name },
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
            val modules = project.xmakeAnalysis.modules

            assertEquals("hello3", modules.resolvePath("hello3", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(modules.isVisible("hello3", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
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
            val modules = project.xmakeAnalysis.modules

            assertEquals("hello4", modules.resolvePath("h", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertNull(modules.resolvePath("hello4", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertFalse(modules.isVisible("hello4", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile))
            assertTrue(modules.visibleFunctions("hello4", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile).isEmpty())
            val context = ApiLookupView.SCRIPT_GLOBAL_ROOT
            val direct = modules.completionMembers("hello4", context, xmakeFile)
            assertTrue(direct.children.isEmpty())
            assertTrue(direct.functions.isEmpty())

            // The inferred receiver carries the canonical path even though only h is bound.
            val inferred = modules.completionMembers("hello4", context, xmakeFile, hasUnknownMembers = true)
            assertEquals(listOf("greet"), inferred.functions.map { it.name })
            assertEquals(inferred.functions, modules.receiverFunctions("hello4", context, xmakeFile))
            assertEquals(inferred.functions, modules.completionMembers("h", context, xmakeFile).functions)
        }
    }
}
