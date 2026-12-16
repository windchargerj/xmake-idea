package io.xmake.lang.xmake.ide.navigation

import com.intellij.model.psi.impl.allDeclarations
import com.intellij.model.psi.impl.targetDeclarationAndReferenceSymbols
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.util.TextRange
import com.intellij.testFramework.DumbModeTestUtils
import io.xmake.lang.XMakeTestCase

@Suppress("UnstableApiUsage")
class XMakeDeclarationProviderTest : XMakeTestCase() {

    fun testCaretInsideLocalNameFindsTheWholeDeclaration() {
        val file = configureXMakeLua("local val<caret>ue = 1")
        val identifier = identifierAtCaret()
        val declaration = file.allDeclarations().single()

        assertSame(identifier, declaration.declaringElement)
        assertEquals(TextRange(0, identifier.textLength), declaration.rangeInDeclaringElement)
        val (symbols, _) = targetDeclarationAndReferenceSymbols(file, myFixture.caretOffset)
        assertEquals(declaration.symbol, symbols.single())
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
