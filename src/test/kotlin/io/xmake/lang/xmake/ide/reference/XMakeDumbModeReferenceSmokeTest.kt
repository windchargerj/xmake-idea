package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbService
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.PsiReference
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.util.ProcessingContext
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier

/**
 * Smoke tests that verify reference resolution does not NPE or silently fail during dumb mode.
 *
 * These tests enter dumb mode synchronously and check that the reference provider
 * returns non-null resolve targets for local declarations and imported module members.
 */
class XMakeDumbModeReferenceSmokeTest : XMakeTestCase() {

    private val provider = XMakeReferenceProvider()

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

    fun testLocalVariableReferenceResolvesInDumbMode() {
        code {
            """
            local foo = 42
            print(fo<caret>o)
            """
        }.editor {
            runInDumbModeOnEdt {
                assertTrue(DumbService.getInstance(project).isDumb)

                val reference = findReferenceAtCaret(expectedName = "foo")
                val resolved = reference.resolve()
                assertNotNull(
                    "Expected local variable 'foo' to resolve to a non-null PsiElement in dumb mode",
                    resolved
                )
                assertTrue(
                    "Expected resolved element to be a PsiNameIdentifierOwner but got ${resolved?.javaClass?.name}",
                    resolved is PsiNameIdentifierOwner
                )
                assertEquals("foo", (resolved as PsiNameIdentifierOwner).name)
                assertEquals("foo", resolved.nameIdentifier?.text)
                assertTrue(
                    "Expected declaration target to appear before the reference",
                    resolved.textOffset < reference.element.textOffset
                )
            }
        }
    }

    fun testImportedModuleMemberReferenceResolvesInDumbMode() {
        code {
            """
            target("test")
                on_load(function (target)
                    import("core.base.json")
                    json.en<caret>code({})
                end)
            target_end()
            """
        }.editor {
            runInDumbModeOnEdt {
                assertTrue(DumbService.getInstance(project).isDumb)

                val reference = findReferenceAtCaret(expectedName = "encode")
                val resolved = reference.resolve()
                assertNotNull(
                    "Expected imported module member 'encode' to resolve to a non-null PsiElement in dumb mode",
                    resolved
                )
            }
        }
    }

    private fun findReferenceAtCaret(expectedName: String): PsiReference {
        val caretOffset = myFixture.caretOffset
        val identifier = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .asSequence()
            .filter { it.text == expectedName }
            .minByOrNull { candidate ->
                when {
                    caretOffset in candidate.textRange.startOffset..candidate.textRange.endOffset -> 0
                    caretOffset < candidate.textRange.startOffset -> candidate.textRange.startOffset - caretOffset
                    else -> caretOffset - candidate.textRange.endOffset
                }
            }
        val reference = identifier?.let {
            provider.getReferencesByElement(it, ProcessingContext()).firstOrNull()
        }
        return requireNotNull(reference) {
            "Reference '$expectedName' not found at caret"
        }
    }
}
