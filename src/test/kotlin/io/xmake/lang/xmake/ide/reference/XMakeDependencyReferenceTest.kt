package io.xmake.lang.xmake.ide.reference

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations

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
    }.editor {
        val candidates = XMakeDeclarations.resolvedReferences(file)
            .filter { it.string.textRange.contains(caretOffset) }
            .map { it.key.kind }.toSet()
        assertEquals(setOf("target", "option"), candidates)
        val dependency = requireNotNull(file.findReferenceAt(caretOffset))
        assertNull(dependency.resolve())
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
