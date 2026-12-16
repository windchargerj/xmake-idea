package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.arguments.resolveMemberApi
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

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

            val binding = requireNotNull(project.xmakeAnalysis.imports.findReceiverBindingFacts(xmakeFile, "h"))
            val inferred = modules.completionMembers("hello4", context, xmakeFile, binding = binding)
            assertEquals(listOf("greet"), inferred.functions.map { it.name })
            assertEquals(binding.apis, inferred.functions)
            assertEquals(inferred.functions, modules.completionMembers("h", context, xmakeFile).functions)
        }
    }

    fun testSamePathKeepsTheBoundRootAcrossAssignmentsAndRebinding() {
        code {
            file("mods/a/hello.lua", luaModule("from_a", "shared"))
            file("mods/b/hello.lua", luaModule("from_b", "shared"))
            targetHook(body = """
                local first = import("hello", {rootdir = "mods/a", alias = "current"})
                local saved = current
                local copy = first
                local second = import("hello", {rootdir = "mods/b", alias = "current"})
                saved.shared()
                copy.shared()
                current.shared()
                second.shared()
            """)
        }.editor {
            val calls = identifiers("shared")
            assertEquals(4, calls.size)
            for ((call, root) in calls.zip(listOf("a", "a", "b", "b"))) {
                val context = LookupContext.forIdentifier(call)
                val resolution = IdentifierResolution(call, context)
                val result = resolution.resolveMember() as ApiResolutionResult.Resolved
                assertEquals("hello.shared", result.api.fullName)
                val target = requireNotNull(result.declaration?.resolveDeclarationElement())
                assertEquals(projectFile("mods/$root/hello.lua").virtualFile, target.containingFile.virtualFile)

                val receiver = requireNotNull(resolution.memberCall).receiver
                val binding = requireNotNull(IdentifierTypeInference.inferValue(receiver, context)?.importedModule)
                val members = project.xmakeAnalysis.modules.completionMembers("hello", context, xmakeFile, call, binding)
                assertEquals(setOf("from_$root", "shared"), members.functions.map { it.name }.toSet())
            }
        }
    }

    fun testLocalModuleDoesNotBorrowMissingMembersFromTheCatalog() {
        code {
            file("core/base/json.lua", luaModule("custom"))
            targetHook(body = """
                local json = import("core.base.json")
                local copy = json
                copy.custom()
                copy.encode()
            """)
        }.editor {
            val local = identifiers("custom").single()
            val missing = identifiers("encode").single()
            assertEquals("core.base.json.custom", (local.parent as LuaFunctionCall).resolveMemberApi()?.fullName)
            assertNull((missing.parent as LuaFunctionCall).resolveMemberApi())
            val resolution = IdentifierResolution(missing, LookupContext.forIdentifier(missing))
            assertSame(ApiResolutionResult.NotFound, resolution.resolve())
            assertFalse(requireNotNull(resolution.directMember).isVisible)
        }
    }

    fun testEmptyLocalModuleShadowsCatalogFunctionsEvenThroughAnAlias() {
        code {
            file("core/base/json.lua", "local internal = {}")
            targetHook(body = """
                import("core.base.json", {alias = "codec"})
                codec.encode()
            """)
        }.editor {
            val call = identifiers("encode").single()
            val context = LookupContext.forIdentifier(call)
            val analysis = project.xmakeAnalysis
            assertTrue(analysis.catalog.importableModuleApis("core.base.json").any { it.name == "encode" })
            assertTrue(analysis.modules.isVisible("codec", context, xmakeFile, call))
            assertTrue(analysis.modules.completionMembers("codec", context, xmakeFile, call).functions.isEmpty())
            assertSame(ApiResolutionResult.NotFound, IdentifierResolution(call, context).resolveMember())
        }
    }

    fun testCallingAnImportDoesNotCopyItsMembersToTheResult() {
        code {
            file("factory.lua", luaModule("create"))
            targetHook(body = """
                local factory = import("factory")
                local product = factory()
                local other = import("factory").create()
                product.create()
                other.create()
            """)
        }.editor {
            for (name in listOf("product", "other")) {
                val receiver = identifiers(name).last()
                assertNull(IdentifierTypeInference.inferType(receiver, LookupContext.forIdentifier(receiver)))
            }
        }
    }
}
