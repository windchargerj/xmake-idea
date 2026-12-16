package io.xmake.lang.xmake.ide.reference

import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import org.junit.Assert.assertThrows
import org.junit.function.ThrowingRunnable

class XMakeDependencyReferenceTest : XMakeTestCase() {

    fun testSharedDependencyCannotChooseBetweenATargetAndAnOption() = code {
        """
        local function configure()
            add_deps("co<caret>re")
        end
        target("core")
        option("core")
        target("app", function() configure() end)
        option("fast", function() configure() end)
        """
    }.reference {
        resolvesNothing()
    }

    // The first call always adds a target dependency. The second adds an option
    // dependency unless debug mode switches the active scope to target("other").
    private fun conditionalDependencyAt(api: String) = code {
        """
        target("lib")
        option("lib")
        local function wire()
            if is_mode("debug") then target("other") end
            add_deps("lib")
        end
        target("app")
            wire()
        option("feature")
            wire()
        """.replace("""$api("lib")""", """$api("l<caret>ib")""")
    }

    fun testDependencyWithAModeDependentKindHasNoUniqueNavigationTarget() {
        conditionalDependencyAt("add_deps").reference { resolvesNothing() }
    }

    fun testRenamingEitherLibConflictsWithTheSharedDependency() {
        for (kind in listOf("target", "option")) {
            conditionalDependencyAt(kind).editor {
                val original = file.text
                val conflict = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable {
                    renameAtCaret("base")
                })
                assertTrue("$kind: ${conflict.messages}", conflict.messages.any { it.contains("ambiguous") })
                view().documentIsExactly(original)
            }
        }
    }

    fun testHelperCalledFromTwoNamespacesResolvesTheCommonGlobalTarget() = code {
        """
        target("core")
        target_end()
        local function configure()
            add_deps("co<caret>re")
        end
        namespace("client")
            target("app", function() configure() end)
        namespace_end()
        namespace("server")
            target("app", function() configure() end)
        namespace_end()
        """
    }.reference {
        val declaration = resolves()
        assertEquals(caretElement().containingFile.text.indexOf("\"core\""), declaration.textRange.startOffset)
    }

    fun testAComputedTargetNameDoesNotDeclareTheKindInItsTable() = code {
        """
        local name = "core"
        target(name, {kind = "static"})
        target("app")
            add_deps("st<caret>atic")
        """
    }.editor {
        assertEquals(listOf("app"), XMakeDeclarations.shortNames(file, "target"))
        val dependency = requireNotNull(file.findReferenceAt(caretOffset))
        assertNull(dependency.resolve())
    }
}
