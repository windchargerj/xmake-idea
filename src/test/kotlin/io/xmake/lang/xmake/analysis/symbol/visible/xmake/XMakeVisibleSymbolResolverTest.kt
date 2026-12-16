package io.xmake.lang.xmake.analysis.symbol.visible.xmake

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver
import io.xmake.lang.xmake.language.XMakeFile
import java.util.concurrent.TimeUnit

class XMakeVisibleSymbolResolverTest : XMakeTestCase() {

    fun testImportedSymbolCarriesDetachedBindingLocation() {
        val identifier = importedModuleIdentifier()

        ReadAction.computeBlocking<Unit, RuntimeException> {
            val resolved = XMakeVisibleSymbolResolver.resolve(
                identifier,
                ApiLookupView.SCRIPT_GLOBAL_ROOT,
            ) as? VisibleSymbol.ImportedModule

            assertNotNull(resolved)
            val file = identifier.containingFile as XMakeFile
            assertEquals(file.virtualFile.path, resolved?.bindingLocation?.fileIdentity?.value)
            assertEquals(file.text.indexOf("import(\"core.base.json\")"), resolved?.bindingLocation?.offset)
        }
    }

    fun testImportedDeclarationElementIsResolvedOnlyOnDemand() {
        val identifier = importedModuleIdentifier()

        ReadAction.computeBlocking<Unit, RuntimeException> {
            val declaration = XMakeVisibleSymbolResolver.findImportDeclaration(
                identifier,
                ApiLookupView.SCRIPT_GLOBAL_ROOT,
            )

            assertTrue(declaration != null && declaration.isValid)
            assertTrue(declaration?.text?.contains("import(\"core.base.json\")") == true)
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

    fun testLookupViewKeepsDomainAndConfigurationBoundaries() {
        val configuration = ApiLookupView.configuration(ConfigurationScopeKind.TARGET)
        assertTrue(configuration.primary.isConfiguration)
        assertEquals(ConfigurationScopeKind.TARGET, configuration.primary.configurationScopeKind)
        val unknownKind = ApiLookupView.configuration(ConfigurationScopeKind.UNKNOWN)
        assertTrue(unknownKind.primary is ExecutionScope.Configuration)
        assertNull(unknownKind.primary.configurationScopeKind)
        assertFalse(ApiLookupView.SCRIPT_GLOBAL_ROOT.includesEnvironmentBindings)
    }

    fun testImportBindingQueryRequiresCallerReadAccess() {
        val identifier = importedModuleIdentifier()

        val failure = ApplicationManager.getApplication().executeOnPooledThread<Throwable?> {
            runCatching {
                XMakeVisibleSymbolResolver.find(
                    name = "json",
                    context = ApiLookupView.SCRIPT_GLOBAL_ROOT,
                    lookupPlace = identifier,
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
