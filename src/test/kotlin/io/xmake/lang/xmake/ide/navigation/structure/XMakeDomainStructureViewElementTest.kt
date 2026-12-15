package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall

class XMakeDomainStructureViewElementTest : XMakeTestCase() {

    fun testBuildsTopLevelDomainChildrenFromDomainRegionProjection() {
        code {
            """
            target("demo")
                add_files("src/main.cpp")
            target_end()
            option("feat")
                set_default(false)
            option_end()
            """
        }.editor {
            val root = XMakeDomainStructureViewElement(file)
            val children = root.children
                .filterIsInstance<StructureViewTreeElement>()
                .mapNotNull { it.presentation.presentableText }

            assertEquals(listOf("Target", "Option"), children)
        }
    }

    fun testPreservesAnonymousNamespaceProjectionAsStructureNode() {
        code {
            """
            local ns = "demo"
            namespace(ns)
                target("app")
                    add_files("src/main.cpp")
                target_end()
            namespace_end()
            """
        }.editor {
            val root = XMakeDomainStructureViewElement(file)
            val namespace = root.children
                .filterIsInstance<StructureViewTreeElement>()
                .single { it.presentation.presentableText == "Namespace" }
            val namespaceChildren = namespace.children
                .filterIsInstance<StructureViewTreeElement>()
                .map { it.presentation.presentableText to it.presentation.locationString }

            assertEquals("ns", namespace.presentation.locationString)
            assertEquals(listOf("Target" to "app"), namespaceChildren)
        }
    }

    fun testPreservesNamespaceAsStructureNode() {
        code {
            """
            namespace("demo")
                target("app")
                    add_files("src/main.cpp")
                target_end()
            namespace_end()
            option("root")
                set_default(false)
            option_end()
            """
        }.editor {
            val root = XMakeDomainStructureViewElement(file)
            val children = root.children.filterIsInstance<StructureViewTreeElement>()
            val namespace = children.single { it.presentation.presentableText == "Namespace" }
            val namespaceChildren = namespace.children
                .filterIsInstance<StructureViewTreeElement>()
                .map { it.presentation.presentableText to it.presentation.locationString }

            assertEquals(listOf("Namespace", "Option"), children.map { it.presentation.presentableText })
            assertEquals("demo", namespace.presentation.locationString)
            assertEquals(listOf("Target" to "app"), namespaceChildren)
        }
    }

    fun testStructureModelTreatsNamespaceWithChildrenAsExpandable() {
        code {
            """
            namespace("demo")
                target("app")
                    add_files("src/main.cpp")
                target_end()
            namespace_end()
            """
        }.editor {
            val model = XMakeDomainStructureViewModel(file as io.xmake.lang.xmake.language.XMakeFile)
            val namespace = model.root.children
                .filterIsInstance<StructureViewTreeElement>()
                .single { it.presentation.presentableText == "Namespace" }

            assertFalse(model.isAlwaysLeaf(namespace))
            assertTrue(model.isAlwaysShowsPlus(namespace))
        }
    }

    fun testAlphaSortKeyUsesDisplayedStructureName() {
        code {
            """
            target("zeta")
                add_files("src/main.cpp")
            target_end()
            """
        }.editor {
            val child = XMakeDomainStructureViewElement(file).children
                .filterIsInstance<XMakeDomainStructureViewElement>()
                .single()

            assertEquals("Target zeta", child.alphaSortKey)
        }
    }

    fun testDomainRegionPresentationReadsNameFromOpeningCall() {
        code {
            """
            target('demo')
                add_files("src/main.cpp")
            target_end()
            """
        }.editor {
            val call = requireNotNull(PsiTreeUtil.findChildOfType(file, LuaFunctionCall::class.java))
            val presentation = XMakeDomainRegionItemPresentation(call)

            assertEquals("Target", presentation.presentableText)
            assertEquals("demo", presentation.locationString)
        }
    }
}
