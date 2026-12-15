package io.xmake.lang.xmake.analysis.symbol.visible.xmake

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.language.XMakeFile

class XMakeVisibleOverlaySymbolResolverTest : XMakeTestCase() {

    fun testImportedSymbolCarriesDetachedBindingLocation() {
        val identifier = importedModuleIdentifier()

        ReadAction.computeBlocking<Unit, RuntimeException> {
            val resolved = XMakeVisibleOverlaySymbolResolver.resolve(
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
            val declaration = XMakeVisibleOverlaySymbolResolver.resolveSyntheticDeclarationElement(
                identifier,
                ApiLookupView.SCRIPT_GLOBAL_ROOT,
            )

            assertTrue(declaration != null && declaration.isValid)
            assertTrue(declaration?.text?.contains("import(\"core.base.json\")") == true)
        }
    }

    fun testSyntheticBindingQueryRequiresCallerReadAccess() {
        val identifier = importedModuleIdentifier()

        val failure = ApplicationManager.getApplication().executeOnPooledThread<Throwable?> {
            runCatching {
                XMakeVisibleOverlaySymbolResolver.find(
                    name = "json",
                    context = ApiLookupView.SCRIPT_GLOBAL_ROOT,
                    lookupPlace = identifier,
                )
            }.exceptionOrNull()
        }.get()

        assertTrue("synthetic binding query must require caller read access", failure is AssertionError)
    }

    private fun importedModuleIdentifier(): LuaIdentifier {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json<caret>.encode({})
                end)
            target_end()
            """.trimIndent()
        )
        val caretOffset = myFixture.caretOffset
        return PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .filter { identifier -> identifier.text == "json" }
            .minByOrNull { identifier ->
                kotlin.math.abs(identifier.textRange.startOffset - caretOffset)
            }
            ?: error("No json identifier near caret")
    }
}
