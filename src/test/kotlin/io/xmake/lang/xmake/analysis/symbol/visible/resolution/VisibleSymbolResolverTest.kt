package io.xmake.lang.xmake.analysis.symbol.visible.resolution

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Plugin-local visible symbol synthesis coverage.
 *
 * This suite protects how the IDE turns imports and inherited APIs into
 * synthetic resolution targets for later semantic layers.
 */
class VisibleSymbolResolverTest : XMakeTestCase() {

    fun testResolvesImportedModuleAsSyntheticVisibleSymbol() {
        val identifier = checkedIdentifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    js<caret>on.encode({})
                end)
            target_end()
            """.trimIndent(),
            "json"
        )

        val resolved =
            VisibleSymbolResolver.resolve(identifier, ApiLookupView.SCRIPT_GLOBAL_ROOT) as? VisibleSymbol.ImportedModule
        assertNotNull(resolved)
        assertEquals(
            XMakeType.Module(ModulePath("core.base.json"), hasUnknownMembers = true),
            resolved?.inferredType
        )
    }

    fun testExplicitDescriptionContextDoesNotResolveImportedModule() {
        val identifier = checkedIdentifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    js<caret>on.encode({})
                end)
            target_end()
            """.trimIndent(),
            "json"
        )

        assertNull(VisibleSymbolResolver.resolve(identifier, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
    }

    fun testFindUsesBeforeOffsetForSyntheticImports() {
        val identifier = checkedIdentifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    js<caret>on.encode({})
                end)
            target_end()
            """.trimIndent(),
            "json"
        )
        val beforeImportOffset = myFixture.file.text.indexOf("import(\"core.base.json\")")

        val resolved = VisibleSymbolResolver.find(
            place = identifier,
            name = "json",
            beforeOffset = beforeImportOffset,
            context = ApiLookupView.SCRIPT_GLOBAL_ROOT
        )

        assertNull(resolved)
    }

    fun testResolvesInheritedApiAsSyntheticVisibleSymbol() {
        val identifier = checkedIdentifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true})
                    enco<caret>de({})
                end)
            target_end()
            """.trimIndent(),
            "encode"
        )

        val resolved =
            VisibleSymbolResolver.resolve(identifier, ApiLookupView.SCRIPT_GLOBAL_ROOT) as? VisibleSymbol.InheritedApi
        assertNotNull(resolved)
        assertEquals("encode", resolved?.name)
    }

    fun testInheritedApiHasSyntheticDeclarationWithoutPhysicalElement() {
        val identifier = checkedIdentifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true})
                    enco<caret>de({})
                end)
            target_end()
            """.trimIndent(),
            "encode"
        )

        val context = ApiLookupView.SCRIPT_GLOBAL_ROOT

        assertTrue(XMakeVisibleOverlaySymbolResolver.hasSyntheticDeclaration(identifier, context))
        assertNull(XMakeVisibleOverlaySymbolResolver.resolveSyntheticDeclarationElement(identifier, context))
    }

    fun testBuiltinModuleDoesNotCountAsSyntheticDeclaration() {
        val identifier = checkedIdentifierAtCaret(
            """
            local copy = pa<caret>th
            """.trimIndent(),
            "path"
        )
        val context = ApiLookupView.DESCRIPTION_GLOBAL_ROOT

        assertFalse(XMakeVisibleOverlaySymbolResolver.hasSyntheticDeclaration(identifier, context))
        assertNull(XMakeVisibleOverlaySymbolResolver.resolveSyntheticDeclarationElement(identifier, context))
    }

    fun testHookParameterDoesNotLeakToFollowingTopLevelTargetCall() {
        val identifier = checkedIdentifierAtCaret(
            """
            target("one")
                after_build(function (target)
                    print(target:name())
                end)
            tar<caret>get("two")
                set_kind("binary")
            target_end()
            """.trimIndent(),
            "target"
        )

        val context = LookupContext.forIdentifier(identifier)
        val resolved = VisibleSymbolResolver.resolve(identifier, context) as? VisibleSymbol.BuiltinApi
        assertNotNull(resolved)
        assertEquals("target", resolved?.api?.name)
    }

    fun testUnresolvedGotoLabelDoesNotFallThroughToXmakeOverlay() {
        val identifier = checkedIdentifierAtCaret(
            """
            goto tar<caret>get
            """.trimIndent(),
            "target"
        )

        assertNull(VisibleSymbolResolver.resolve(identifier, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
    }

    fun testAddImportsDoesNotExposeSyntheticModuleInDescriptionDomain() {
        val identifier = checkedIdentifierAtCaret(
            """
            target("demo")
                add_imports("core.base.json")
                js<caret>on.encode({})
            target_end()
            """.trimIndent(),
            "json"
        )

        val context = LookupContext.forIdentifier(identifier)
        assertNull(VisibleSymbolResolver.resolve(identifier, context))
    }

    fun testResolvesBuiltinModuleAsVisibleSymbol() {
        val identifier = checkedIdentifierAtCaret(
            """
            local copy = pa<caret>th
            """.trimIndent(),
            "path"
        )

        val resolved = VisibleSymbolResolver.resolve(
            identifier,
            ApiLookupView.DESCRIPTION_GLOBAL_ROOT
        ) as? VisibleSymbol.BuiltinModule

        assertNotNull(resolved)
        assertEquals("path", resolved?.modulePath?.value)
    }

    private fun checkedIdentifierAtCaret(code: String, expectedName: String): LuaIdentifier {
        val identifier = identifierAtCaret(code)
        assertEquals(expectedName, identifier.name)
        return identifier
    }
}
