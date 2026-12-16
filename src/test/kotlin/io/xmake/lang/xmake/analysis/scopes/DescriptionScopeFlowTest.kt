package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.analysis.scopes.model.namespaceDepth
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.OPTION
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.TARGET
import junit.framework.TestCase

class DescriptionScopeFlowTest : TestCase() {
    private val global = DescriptionScopeFlow.global
    private val target = requireNotNull(DescriptionScopeFlow.atEntry(ApiLookupView.configuration(TARGET)))
    private val option = requireNotNull(DescriptionScopeFlow.atEntry(ApiLookupView.configuration(OPTION)))

    fun testOnlyNamespacesContributeToTheQualifiedPath() {
        val outer = target.enterNamespace("outer", offset = 10)
        val inner = outer.enterNamespace("inner", offset = 20)
        val root = inner.lookupView.primary.root as DomainRoot.Namespace

        assertEquals(listOf("outer", "inner"), root.identityPath)
        assertEquals(2, namespaceDepth(root))
        assertEquals(1, namespaceDepth(root.parent))
        assertEquals(0, namespaceDepth(DomainRoot.Global))
        assertEquals(0, namespaceDepth(DomainRoot.Unknown))

        val restored = inner.leaveNamespace()
        assertEquals(outer.lookupView.possibleScopes, restored.lookupView.possibleScopes)
        assertEquals(target.lookupView.possibleScopes, restored.leaveNamespace().lookupView.possibleScopes)
    }

    fun testTargetAndOptionHaveNoUniqueApiScopeInEitherBranchOrder() {
        val either = ExecutionScope.Configuration(setOf(TARGET, OPTION))
        for (branches in listOf(listOf(target, option), listOf(option, target))) {
            val exhaustive = global.join(branches).lookupView
            assertEquals(setOf(either), exhaustive.possibleScopes.toSet())
            assertNull(exhaustive.commonDescriptionApiScopeKind)

            val optional = global.join(branches + global).lookupView
            assertEquals(setOf(either, ExecutionScope.Description()), optional.possibleScopes.toSet())
            assertNull(optional.commonDescriptionApiScopeKind)
        }
    }

    fun testLeavingANamespaceOnlyRestoresThePathsStillInsideIt() {
        val tools = ExecutionScope.Description(DomainRoot.Namespace("tools"))
        for (parent in listOf(global, target)) {
            val inside = parent.enterNamespace("tools", offset = 10)
            val restored = inside.leaveNamespace()
            val saved = parent.lookupView.primary
            for (branches in listOf(listOf(inside, restored), listOf(restored, inside))) {
                val joined = inside.join(branches)
                assertEquals(tools, joined.lookupView.primary)
                assertEquals(setOf(tools, saved), joined.lookupView.possibleScopes.toSet())
                assertEquals(listOf(saved), joined.leaveNamespace().lookupView.possibleScopes)
            }
        }
    }
}
