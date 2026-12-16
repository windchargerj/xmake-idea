package io.xmake.lang.xmake.analysis.names

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.identifiers.ReferenceTarget
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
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

    fun testInheritedApiHasImportBindingWithoutPhysicalDeclaration() {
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

        assertTrue(VisibleSymbolResolver.resolve(identifier, context) is VisibleSymbol.InheritedApi)
        val target = IdentifierReferenceQuery.resolve(identifier) as ReferenceTarget.Api
        assertEquals("core.base.json.encode", target.api.fullName)
        assertNull(target.importedDeclaration)
    }

    fun testBuiltinModuleHasNoImportBinding() {
        val identifier = checkedIdentifierAtCaret(
            """
            local copy = pa<caret>th
            """.trimIndent(),
            "path"
        )
        val context = ApiLookupView.DESCRIPTION_GLOBAL_ROOT

        assertTrue(VisibleSymbolResolver.resolve(identifier, context) is VisibleSymbol.BuiltinModule)
        assertNull(IdentifierReferenceQuery.resolve(identifier))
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

    fun testUnresolvedGotoLabelDoesNotResolveToBuiltinApi() {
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
