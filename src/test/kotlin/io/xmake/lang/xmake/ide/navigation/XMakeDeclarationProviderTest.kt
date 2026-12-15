package io.xmake.lang.xmake.ide.navigation

import com.intellij.model.psi.impl.allDeclarations
import com.intellij.model.psi.impl.targetDeclarationAndReferenceSymbols
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbService
import com.intellij.testFramework.DumbModeTestUtils
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.editor.navigation.LuaSymbolDeclarationProvider

@Suppress("UnstableApiUsage")
class XMakeDeclarationProviderTest : XMakeTestCase() {

    fun testWrapperExplicitlyForwardsElementOffsetAndResult() {
        val identifier = identifierAtCaret("local val<caret>ue = 1")
        val offset = myFixture.caretOffset - identifier.textRange.startOffset
        val genericDeclarations = LuaSymbolDeclarationProvider().getDeclarations(identifier, offset)
        val wrapperDeclarations = XMakeDeclarationProvider().getDeclarations(identifier, offset)

        assertSize(1, genericDeclarations)
        assertSize(1, wrapperDeclarations)
        assertSame(identifier, wrapperDeclarations.single().declaringElement)
        assertEquals(genericDeclarations.single().rangeInDeclaringElement, wrapperDeclarations.single().rangeInDeclaringElement)
        assertEquals(genericDeclarations.single().symbol, wrapperDeclarations.single().symbol)
    }

    fun testPlatformAggregationKeepsRegisteredDeclarationAfterIdentityFilter() {
        val file = configureXMakeLua("local val<caret>ue = 1")
        val identifier = identifierAtCaret()

        val declarations = file.allDeclarations()
        val declaration = requireNotNull(declarations.singleOrNull { it.declaringElement === identifier })
        assertEquals(identifier.textRange.length, declaration.rangeInDeclaringElement.length)

        val (declaredSymbols, _) = targetDeclarationAndReferenceSymbols(file, identifier.textOffset)
        assertTrue(declaredSymbols.contains(declaration.symbol))
    }

    fun testPlatformAggregationStaysPsiOnlyInDumbMode() {
        val file = configureXMakeLua("local val<caret>ue = 1")
        val identifier = identifierAtCaret()

        runInDumbModeOnEdt {
            assertTrue(DumbService.getInstance(project).isDumb)
            assertTrue(file.allDeclarations().any { it.declaringElement === identifier })
            assertTrue(targetDeclarationAndReferenceSymbols(file, identifier.textOffset).first.isNotEmpty())
        }
    }

    private fun runInDumbModeOnEdt(block: () -> Unit) {
        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            val application = ApplicationManager.getApplication()
            if (application.isDispatchThread) {
                block()
            } else {
                application.invokeAndWait { block() }
            }
        }
    }
}
