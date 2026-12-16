package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.DomainState
import io.xmake.lang.xmake.analysis.scopes.model.namespaceDepth
import io.xmake.lang.xmake.catalog.api.DomainKind

class PsiDomainContextNamespaceRootTest : XMakeTestCase() {

    fun testStateMarksNamespaceRootFromPsi() {
        val identifier = identifierAtCaret(
            """
            namespace("ns")
                add_de<caret>fines("NS_ROOT")
            namespace_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertEquals(DomainEvidenceSource.PARSED, state.region.evidenceSource)
        assertTrue(state.primaryScope.root is DomainRoot.Namespace)
    }

    fun testRegionsExposeGlobalAndNamespaceScopes() {
        configureXMakeLua(
            """
            namespace("ns")
                target("demo")
                    add_de<caret>fines("NS_ROOT")
                target_end()
            namespace_end()
            """.trimIndent()
        )

        val regions = myFixture.file.xmakeScopes().regions
        assertTrue(regions.any { it.domain == DomainKind.DESCRIPTION })
        assertTrue(regions.any { it.domain == DomainKind.DESCRIPTION && it.root is DomainRoot.Namespace })
        assertTrue(regions.any { it.domain == DomainKind.CONFIGURATION && it.root is DomainRoot.Namespace })
    }

    fun testNestedNamespaceStateRemainsInNamespaceRoot() {
        val identifier = identifierAtCaret(
            """
            namespace("outer")
                namespace("inner")
                    add_de<caret>fines("NS_ROOT")
                namespace_end()
            namespace_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertTrue(state.primaryScope.root is DomainRoot.Namespace)
    }

    fun testNestedNamespaceStatePreservesParentChain() {
        val identifier = identifierAtCaret(
            """
            namespace("outer")
                namespace("inner")
                    add_de<caret>fines("NS_ROOT")
                namespace_end()
            namespace_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        val innerRoot = state.namespaceRoot()
        val outerRoot = innerRoot.parent as? DomainRoot.Namespace ?: error("Expected nested namespace parent")
        assertEquals(DomainRoot.Global, outerRoot.parent)
        assertEquals("inner", innerRoot.name)
        assertEquals("outer", outerRoot.name)
        assertEquals(listOf("outer", "inner"), innerRoot.identityPath)
    }

    fun testInnerNamespaceEndKeepsOuterNamespaceRootActive() {
        val identifier = identifierAtCaret(
            """
            namespace("outer")
                namespace("inner")
                namespace_end()
                add_de<caret>fines("OUTER")
            namespace_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        val root = state.namespaceRoot()
        assertEquals(DomainRoot.Global, root.parent)
        assertEquals("outer", root.name)
    }

    fun testSiblingNamespacesHaveDistinctIdentity() {
        configureXMakeLua(
            """
            namespace("left")
                add_defines("LEFT")
            namespace_end()

            namespace("right")
                add_de<caret>fines("RIGHT")
            namespace_end()
            """.trimIndent()
        )

        val identifiers = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .filter { it.text == "add_defines" }
            .sortedBy { it.textOffset }

        val leftRoot = identifiers.first().domainState().namespaceRoot()
        val rightRoot = identifiers.last().domainState().namespaceRoot()

        assertFalse(leftRoot == rightRoot)
        assertEquals(listOf("left"), leftRoot.identityPath)
        assertEquals(listOf("right"), rightRoot.identityPath)
    }

    fun testNamespaceDepthCountsNamespaceStepsAlone() {
        assertEquals(0, namespaceDepth(DomainRoot.Global))
        assertEquals(0, namespaceDepth(DomainRoot.Unknown))
        assertEquals(1, namespaceDepth(DomainRoot.Namespace("outer")))
        assertEquals(2, namespaceDepth(DomainRoot.Namespace("inner", DomainRoot.Namespace("outer"))))
    }

    fun testDynamicNamespaceNameUsesAnonymousIdentity() {
        val identifier = identifierAtCaret(
            """
            local ns = "dynamic"
            namespace(ns)
                add_de<caret>fines("NS_ROOT")
            namespace_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        val root = state.namespaceRoot()

        assertNull(root.name)
        assertFalse(root.identityPath.contains("ns"))
        assertTrue(root.identity.isNotBlank())
    }

    private fun DomainState.namespaceRoot(): DomainRoot.Namespace =
        primaryScope.root as? DomainRoot.Namespace ?: error("Expected namespace root")
}
