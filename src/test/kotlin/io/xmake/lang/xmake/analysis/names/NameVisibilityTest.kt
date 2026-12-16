package io.xmake.lang.xmake.analysis.names

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.identifiers.ReferenceTarget
import io.xmake.lang.xmake.analysis.imports.importsAt
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.language.XMakeFile
import java.util.concurrent.TimeUnit

class NameVisibilityTest : XMakeTestCase() {

    fun testImportAliasShadowsInheritedFunction() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true})
                    import("core.base.option", {alias = "encode"})
                    enco<caret>de()
                end)
            target_end()
            """.trimIndent()
        )
        val context = ApiLookupView.SCRIPT_GLOBAL_ROOT
        val file = identifier.containingFile as XMakeFile
        assertEquals("core.base.json.encode", file.importsAt(identifier).resolveInheritedApi("encode")?.fullName)
        val resolution = IdentifierResolution(identifier, context)
        val symbol = resolution.visibleSymbol as VisibleSymbol.ImportedModule
        assertEquals("core.base.option", symbol.modulePath.value)
        assertNull(resolution.resolve())
    }

    fun testImportBindsTheLastSegmentOfTheModulePath() {
        val identifier = importedModuleIdentifier()

        ReadAction.computeBlocking<Unit, RuntimeException> {
            val resolved = VisibleSymbolResolver.resolve(
                identifier,
                ApiLookupView.SCRIPT_GLOBAL_ROOT,
            ) as? VisibleSymbol.ImportedModule

            assertNotNull(resolved)
            assertEquals("json", resolved?.name)
            assertEquals("core.base.json", resolved?.modulePath?.value)
        }
    }

    fun testImportedNameNavigatesToItsDeclaration() {
        val identifier = importedModuleIdentifier()

        ReadAction.computeBlocking<Unit, RuntimeException> {
            val declaration = (IdentifierReferenceQuery.resolve(identifier) as ReferenceTarget.Declaration).element
            assertTrue(declaration.isValid)
            val file = identifier.containingFile as XMakeFile
            assertEquals(file.virtualFile.path, declaration.containingFile.virtualFile?.path)
            assertEquals(file.text.indexOf("""import("core.base.json")"""), declaration.textOffset)
            assertEquals("""import("core.base.json")""", declaration.text)
        }
    }

    fun testDescriptionGlobalIsVisibleFromDescriptionAndConfigurationOnly() {
        myFixture.addFileToProject("inc/xmake.lua", "function helper() return 1 end")
        val identifier = identifierAtCaret(
            """
            includes("inc")
            hel<caret>per()
            """.trimIndent(),
        )
        assertEquals("helper", identifier.name)

        ReadAction.computeBlocking<Unit, RuntimeException> {
            assertTrue(
                VisibleSymbolResolver.resolve(identifier, ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
                    is VisibleSymbol.LuaBinding,
            )
            assertTrue(
                VisibleSymbolResolver.resolve(
                    identifier,
                    ApiLookupView.configuration(ConfigurationScopeKind.TARGET),
                ) is VisibleSymbol.LuaBinding,
            )
            assertNull(VisibleSymbolResolver.resolve(identifier, ApiLookupView.SCRIPT_GLOBAL_ROOT))
        }
    }

    fun testTargetApiIsUnavailableInUnknownConfigurationAndScriptScopes() {
        val identifier = identifierAtCaret("add_fi<caret>les()")
        val target = ApiLookupView.configuration(ConfigurationScopeKind.TARGET)
        val unknown = ApiLookupView.configuration(ConfigurationScopeKind.UNKNOWN)

        val symbol = VisibleSymbolResolver.resolve(identifier, target) as VisibleSymbol.BuiltinApi
        assertEquals("add_files", symbol.api.name)
        assertNull(VisibleSymbolResolver.resolve(identifier, unknown))
        assertNull(VisibleSymbolResolver.resolve(identifier, ApiLookupView.SCRIPT_GLOBAL_ROOT))
    }

    fun testAliasIsAScriptReceiverAndDoesNotExposeItsMembersAsGlobals() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "codec"})
                    co<caret>dec.encode({})
                end)
            target_end()
            """.trimIndent()
        )
        val script = ApiLookupView.SCRIPT_GLOBAL_ROOT
        val receiver = VisibleSymbolResolver.resolve(identifier, script) as VisibleSymbol.ImportedModule

        assertEquals("codec", receiver.name)
        assertEquals("core.base.json", receiver.modulePath.value)
        assertNull(VisibleSymbolResolver.find(identifier, "encode", context = script))
        assertNull(VisibleSymbolResolver.resolve(identifier, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertNull(VisibleSymbolResolver.resolve(identifier, ApiLookupView.configuration(ConfigurationScopeKind.TARGET)))
    }

    fun testImportBindingQueryRequiresCallerReadAccess() {
        val identifier = importedModuleIdentifier()

        val failure = ApplicationManager.getApplication().executeOnPooledThread<Throwable?> {
            runCatching {
                VisibleSymbolResolver.find(
                    name = "json",
                    context = ApiLookupView.SCRIPT_GLOBAL_ROOT,
                    place = identifier,
                )
            }.exceptionOrNull()
        }.get(30, TimeUnit.SECONDS)

        assertTrue("import binding query must require caller read access", failure is AssertionError)
    }

    private fun importedModuleIdentifier(): LuaIdentifier =
        identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    js<caret>on.encode({})
                end)
            target_end()
            """.trimIndent()
        )
}
