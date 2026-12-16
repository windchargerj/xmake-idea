package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.arguments.resolveMemberApi
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.ide.completion.candidates.XMakeCompletionCandidate
import io.xmake.lang.xmake.ide.completion.candidates.XMakeModuleCompletionSource
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes

/**
 * Doc-backed module lookup coverage for xmake imports.
 *
 * This suite keeps only import forms and resolvable module paths that are directly
 * described in xmake documentation, such as direct imports, aliases, and root
 * module imports like `import("core")`.
 */
class ProjectModuleVisibilityTest : XMakeTestCase() {

    fun testDoesNotTreatUnimportedExtensionModuleAsVisible() = code {
        targetHook(body = """
            json.encode({})
            core.base.probe()
        """)
    }.editor {
        for (name in listOf("encode", "probe")) {
            assertFalse(receiverOf(identifiers(name).single()) is MemberReceiver.Module)
        }
    }

    fun testTreatsImportedExtensionModuleShortNameAsVisible() = code {
        targetHook(body = """
            import("core.base.json")
            json.encode({})
        """)
    }.editor {
        assertEquals("core.base.json", moduleOf(identifiers("encode").single()).path.value)
    }

    fun testTreatsImportedAliasAsVisible() = code {
        targetHook(body = """
            import("core.base.json", {alias = "j"})
            j.encode({})
        """)
    }.editor {
        assertEquals("core.base.json", moduleOf(identifiers("encode").single()).path.value)
    }

    fun testTreatsAnInheritedModuleAsVisibleUnderSuperOnly() {
        listOf(
            """import("core.base.json", {inherit = true})""",
            """inherit("core.base.json")""",
        ).forEach { importStatement ->
            code {
                targetHook(body = """
                    $importStatement
                    _super.encode({})
                    json.decode("{}")
                """)
            }.editor {
                assertEquals("core.base.json", moduleOf(identifiers("encode").single()).path.value)
                assertFalse(receiverOf(identifiers("decode").single()) is MemberReceiver.Module)
            }
            code { targetHook(body = "$importStatement\njson.<caret>") }.completion {
                hides("encode", "decode")
            }
        }
    }

    fun testTreatsImportedRootModuleSubpathAsVisible() = code {
        targetHook(body = """
            import("core")
            core.base.json.encode({})
            core.base.probe()
        """)
    }.editor {
        assertEquals("core.base.json", moduleOf(identifiers("encode").single()).path.value)
        val probe = identifiers("probe").single()
        val base = moduleOf(probe)
        assertEquals("core.base", base.path.value)
        val children = XMakeModuleCompletionSource.nestedModuleCompletions(project, base, LookupContext.forIdentifier(probe))
        assertContainsElements(children, XMakeCompletionCandidate.Module("json", "core.base"))
    }

    fun testTreatsImportedLocalModuleAsVisibleAndUsesLocalFunctions() = code {
        file("modules/hello1.lua", luaModule("greet"))
        targetHook(body = """
            import("modules.hello1")
            hello1.greet()
        """)
    }.editor {
        val call = identifiers("greet").single()
        val module = moduleOf(call)
        assertEquals("modules.hello1", module.path.value)
        assertEquals(listOf("greet"), completedFunctions(module, call).map { it.name })
    }

    fun testTreatsRootDirImportedLocalModuleAsVisible() = code {
        file("modules/hello3.lua", luaModule("greet"))
        targetHook(body = """
            import("hello3", {rootdir = "modules"})
            hello3.greet()
        """)
    }.editor {
        assertEquals("hello3", moduleOf(identifiers("greet").single()).path.value)
    }

    fun testAliasRootDirImportDoesNotExposeOriginalModulePathAsVisible() {
        val statement = """import("hello4", {rootdir = "modules", alias = "h"})"""
        code {
            file("modules/hello4.lua", luaModule("greet", "farewell"))
            targetHook(body = """
                $statement
                h.greet()
                hello4.greet()
            """)
        }.editor {
            val (aliased, original) = identifiers("greet")
            assertFalse(receiverOf(original) is MemberReceiver.Module)
            val module = moduleOf(aliased)
            assertEquals("hello4", module.path.value)
            val functions = completedFunctions(module, aliased)
            assertEquals(setOf("greet", "farewell"), functions.map { it.name }.toSet())
            assertEquals(requireNotNull(module.exactBinding).apis, functions)
        }
        code { targetHook(body = "$statement\nhello4.<caret>") }.completion { hides("greet", "farewell") }
        code { targetHook(body = "$statement\nh.<caret>") }.completion { shows("greet", "farewell") }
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
                val result = requireNotNull(resolution.resolve())
                assertEquals("hello.shared", result.api.fullName)
                val target = requireNotNull(result.declaration?.resolveDeclarationElement())
                assertEquals(projectFile("mods/$root/hello.lua").virtualFile, target.containingFile.virtualFile)

                val receiver = requireNotNull(resolution.memberCall).receiver as MemberReceiver.Module
                val functions = completedFunctions(receiver, call)
                assertEquals(setOf("from_$root", "shared"), functions.map { it.name }.toSet())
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
            assertEquals("core.base.json.custom", (local.parent as LuaFunctionCall).resolveMemberApi()?.fullName)
            editor.caretModel.moveToOffset(local.textOffset)
            highlighting { caretHas(XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL) }

            val missing = identifiers("encode").single()
            assertNull((missing.parent as LuaFunctionCall).resolveMemberApi())
            assertNull(IdentifierReferenceQuery.resolve(missing))
            editor.caretModel.moveToOffset(missing.textOffset)
            highlighting {
                caretHas(XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD)
                caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL)
            }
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
            val resolution = IdentifierResolution(call, context)
            val module = requireNotNull(resolution.memberCall).receiver as MemberReceiver.Module
            assertEquals("core.base.json", module.path.value)
            assertTrue(completedFunctions(module, call).isEmpty())
            assertNull(resolution.resolve())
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

    private fun completedFunctions(module: MemberReceiver.Module, call: LuaIdentifier) =
        XMakeModuleCompletionSource.nestedModuleCompletions(project, module, LookupContext.forIdentifier(call))
            .filterIsInstance<XMakeCompletionCandidate.Api>()
            .map { it.entry.api }

    private fun moduleOf(call: LuaIdentifier) = receiverOf(call) as MemberReceiver.Module

    private fun receiverOf(call: LuaIdentifier): MemberReceiver =
        requireNotNull(IdentifierResolution(call, LookupContext.forIdentifier(call)).memberCall).receiver
}
