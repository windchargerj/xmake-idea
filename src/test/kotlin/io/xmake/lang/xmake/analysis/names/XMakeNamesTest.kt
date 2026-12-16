package io.xmake.lang.xmake.analysis.names

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.psi.PsiElement
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.project.ProjectImports
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.language.XMakeFile
import java.util.concurrent.TimeUnit

class XMakeNamesTest : XMakeTestCase() {

    fun testMissingNameDoesNotTriggerRepeatedInheritanceSearches() {
        val identifier = importedModuleIdentifier()
        val analysis = project.xmakeAnalysis
        var inheritedLookups = 0
        val countingImports = object : ProjectImports by analysis.imports {
            override fun findInheritedApi(file: XMakeFile, name: String, place: PsiElement?): ApiModel? {
                inheritedLookups++
                return analysis.imports.findInheritedApi(file, name, place)
            }
        }
        val lookup = XMakeNames(analysis.catalog, countingImports, analysis.modules)
        val file = identifier.containingFile as XMakeFile
        assertNull(lookup.findUnqualifiedApi("missing_name", ApiLookupView.SCRIPT_GLOBAL_ROOT, file, identifier))
        assertTrue("Repeated inheritance lookup for a missing name", inheritedLookups <= 1)
    }

    fun testImportAliasShadowsInheritedFunctionInBothLookups() {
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
        val analysis = project.xmakeAnalysis
        assertNotNull(analysis.imports.findInheritedApi(file, "encode", identifier))
        val symbol = VisibleSymbolResolver.resolve(identifier, context) as VisibleSymbol.ImportedModule
        assertEquals("core.base.option", symbol.modulePath.value)
        assertEquals(symbol, analysis.names.resolve("encode", context, file, identifier))
        assertNull(analysis.names.findUnqualifiedApi("encode", context, file, identifier))
    }

    fun testImportedSymbolIdentifiesReceiverAndModule() {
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
            val declaration = identifier.importDeclaration(
                ApiLookupView.SCRIPT_GLOBAL_ROOT,
            )

            assertTrue(declaration != null && declaration.isValid)
            val file = identifier.containingFile as XMakeFile
            assertEquals(file.virtualFile.path, declaration?.containingFile?.virtualFile?.path)
            assertEquals(file.text.indexOf("""import("core.base.json")"""), declaration?.textOffset)
            assertEquals("""import("core.base.json")""", declaration?.text)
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
        val names = project.xmakeAnalysis.names
        val target = ApiLookupView.configuration(ConfigurationScopeKind.TARGET)
        val unknown = ApiLookupView.configuration(ConfigurationScopeKind.UNKNOWN)

        assertEquals("add_files", names.findUnqualifiedApi("add_files", target)?.name)
        assertNull(names.findUnqualifiedApi("add_files", unknown))
        assertNull(names.findUnqualifiedApi("add_files", ApiLookupView.SCRIPT_GLOBAL_ROOT))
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
        val names = project.xmakeAnalysis.names
        val file = identifier.containingFile as XMakeFile
        val script = ApiLookupView.SCRIPT_GLOBAL_ROOT
        val receiver = names.resolve("codec", script, file, identifier) as VisibleSymbol.ImportedModule

        assertEquals("codec", receiver.name)
        assertEquals("core.base.json", receiver.modulePath.value)
        assertNull(names.findUnqualifiedApi("codec", script, file, identifier))
        assertNull(names.findUnqualifiedApi("encode", script, file, identifier))
        assertNull(names.resolve("codec", ApiLookupView.DESCRIPTION_GLOBAL_ROOT, file, identifier))
        assertNull(names.resolve("codec", ApiLookupView.configuration(ConfigurationScopeKind.TARGET), file, identifier))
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
