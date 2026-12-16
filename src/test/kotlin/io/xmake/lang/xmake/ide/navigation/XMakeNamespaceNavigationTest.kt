package io.xmake.lang.xmake.ide.navigation

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.ide.navigation.structure.XMakeDomainStructureViewElement

class XMakeNamespaceNavigationTest : XMakeTestCase() {

    fun testConsecutiveTargetsAreLeafSiblingsInTheNamespaceTree() = code {
        """
        namespace("tools")
            target("lib")
            target("app")
        namespace_end()
        """
    }.editor {
        val namespace = requireNotNull(XMakeDomainStructureViewElement(file).children.single())
        assertEquals("tools", namespace.presentation.locationString)
        val targets = namespace.children.requireNoNulls()
        assertEquals(listOf("lib", "app"), targets.map { it.presentation.locationString })
        for (target in targets) {
            assertTrue(target.presentation.locationString, target.children.isEmpty())
        }
    }

    fun testShortDependencyNavigatesToAndRenamesOnlyTheLocalTarget() = code {
        """
        namespace("client")
            target("lib")
        namespace_end()
        namespace("server")
            target("lib")
            target("app")
                add_deps("l<caret>ib")
        namespace_end()
        """
    }.editor {
        val serverLib = DeclarationKey("target", listOf("server"), "lib")
        val declaration = XMakeDeclarations.declarationSitesOf(file, serverLib).single()
        val reference = requireNotNull(file.findReferenceAt(caretOffset))
        assertSame(declaration.string, reference.resolve())

        renameAtCaret("base").documentIs(
            """
            namespace("client")
                target("lib")
            namespace_end()
            namespace("server")
                target("base")
                target("app")
                    add_deps("base")
            namespace_end()
            """
        )
    }
}
