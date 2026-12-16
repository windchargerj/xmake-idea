package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.TARGET
import org.junit.Assert.assertNotEquals

class PsiDomainContextNamespaceRootTest : XMakeTestCase() {

    fun testNestedTargetInheritsItsNamespaceUntilEachEndRestoresTheParent() = code {
        """
        namespace("outer")
            namespace("inner")
                add_defines("INNER")
                target("app")
                    set_kind("binary")
                target_end()
            namespace_end()
            add_defines("OUTER")
        namespace_end()
        add_defines("GLOBAL")
        """
    }.editor {
        val outer = DomainRoot.Namespace("outer")
        val inner = DomainRoot.Namespace("inner", outer)
        val (outerEntry, innerEntry) = identifiers("namespace")
        assertEquals(ExecutionScope.Description(), LookupContext.forIdentifier(outerEntry).primary)
        assertEquals(ExecutionScope.Description(outer), LookupContext.forIdentifier(innerEntry).primary)
        assertEquals(ExecutionScope.Description(inner), LookupContext.forIdentifier(identifiers("target").single()).primary)
        val (inside, parent, outside) = identifiers("add_defines")
        val namespace = inside.domainState()
        assertEquals(ExecutionScope.Description(inner), namespace.primaryScope)
        assertEquals(DomainEvidenceSource.PARSED, namespace.region.evidenceSource)
        assertEquals(ExecutionScope.Description(outer), parent.domainState().primaryScope)
        assertEquals(ExecutionScope.Description(), outside.domainState().primaryScope)

        val target = identifiers("set_kind").single().domainState()
        assertEquals(ExecutionScope.Configuration(setOf(TARGET), inner), target.primaryScope)
        assertEquals(file.text.indexOf("target("), target.region.rangeStartOffset)
        assertEquals(file.text.indexOf("target_end()") + "target_end()".length, target.region.rangeEndOffset)
        assertEquals(file.text.indexOf("namespace_end()") + "namespace_end()".length, namespace.region.rangeEndOffset)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
    }

    fun testReopeningANamespaceFindsItsOwnTargetAfterASiblingDeclaresTheSameName() = code {
        """
        namespace("client")
            target("lib")
        namespace_end()
        namespace("server")
            target("lib")
        namespace_end()
        namespace("client")
            target("app")
                add_deps("l<caret>ib")
        namespace_end()
        """
    }.editor {
        val (client, server, app) = identifiers("target")
        val clientRoot = client.domainState().primaryScope.root as DomainRoot.Namespace
        val serverRoot = server.domainState().primaryScope.root as DomainRoot.Namespace
        assertEquals(listOf("client"), clientRoot.identityPath)
        assertEquals(listOf("server"), serverRoot.identityPath)
        assertEquals(clientRoot, app.domainState().primaryScope.root)
        val firstEnd = identifiers("namespace_end").first().domainState()
        assertEquals(ExecutionScope.Description(DomainRoot.Namespace("client")), firstEnd.primaryScope)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())

        val dependency = requireNotNull(file.findReferenceAt(caretOffset))
        val declaration = requireNotNull(dependency.resolve())
        assertEquals(file.text.indexOf("\"lib\""), declaration.textRange.startOffset)
    }

    fun testDynamicNamespaceNamesDoNotTreatTheVariableAsAName() = code {
        """
        local ns = os.getenv("CLIENT_NAMESPACE") or "client"
        namespace(ns)
            add_defines("CLIENT")
        namespace_end()
        ns = os.getenv("SERVER_NAMESPACE") or "server"
        namespace(ns)
            add_defines("SERVER")
        namespace_end()
        """
    }.editor {
        val (client, server) = identifiers("add_defines").map {
            it.domainState().primaryScope.root as DomainRoot.Namespace
        }
        val roots = file.xmakeScopes().regions.map { it.root }.filterIsInstance<DomainRoot.Namespace>()
        assertEquals(setOf(client, server), roots.toSet())
        assertNotEquals(client.identityPath, server.identityPath)
        for (root in roots) {
            assertNull(root.name)
            assertEquals(listOf(root.identity), root.identityPath)
            assertFalse("ns" in root.identityPath)
        }
    }

    fun testNamespaceCallbackClosesItsInnerTargetOnReturn() = code {
        """
        namespace("simple", function() target("first") end)
        target("between")
        target_end()
        namespace("tools", function()
            local options = { define = "TOOLS" }
            add_defines(options.define)
            target("inside")
        end)
        add_defines("GLOBAL")
        target("outside")
        """
    }.editor {
        val tools = DomainRoot.Namespace("tools")
        val (defines, global) = identifiers("add_defines")
        assertEquals(ExecutionScope.Description(tools), defines.domainState().primaryScope)
        assertEquals(ExecutionScope.Description(), global.domainState().primaryScope)
        val (first, between, inside, outside) = identifiers("target")
        val target = ExecutionScope.Configuration(setOf(TARGET))
        assertEquals(target.copy(root = DomainRoot.Namespace("simple")), first.domainState().primaryScope)
        assertEquals(target, between.domainState().primaryScope)
        assertEquals(target.copy(root = tools), inside.domainState().primaryScope)
        assertEquals(target, outside.domainState().primaryScope)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
    }
}
