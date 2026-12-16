package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.identifiers.CallClassifier
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind
import io.xmake.lang.xmake.analysis.scopes.LookupContext

class QualifiedMemberCallTest : XMakeTestCase() {
    fun testImportedAliasResolvesToItsQualifiedApi() = code {
        targetHook(body = """
            import("core.base.json", {alias = "j"})
            j.enco<caret>de({})
        """)
    }.editor {
        val identifier = identifierAtCaret()
        val api = requireNotNull(IdentifierResolution(identifier, LookupContext.forIdentifier(identifier)).resolve())
        assertEquals("core.base.json.encode", api.api.fullName)
        assertEquals(XMakeCallKind.MODULE_CALL, CallClassifier.classify(identifier)?.kind)
    }

    fun testBuiltinModuleFunctionIsVisible() = code {
        targetHook(body = """path.jo<caret>in("a", "b")""")
    }.editor {
        val identifier = identifierAtCaret()
        val resolution = IdentifierResolution(identifier, LookupContext.forIdentifier(identifier))
        assertEquals("path.join", resolution.resolve()?.api?.fullName)
        assertFalse(resolution.isUnresolvedCall())
    }

    fun testVerifiedInstanceResolvesOnlyKnownMethods() = code {
        targetHook(body = """
            target:name()
            target:add("defines", "DEBUG")
            target:missing_member()
        """)
    }.editor {
        val methods = identifiers("name", "add")
        assertEquals(listOf("name", "add"), methods.map { it.name })
        for (identifier in methods) {
            val resolution = IdentifierResolution(identifier, LookupContext.forIdentifier(identifier))
            val api = requireNotNull(resolution.resolve()).api
            assertEquals(identifier.name, api.name)
            assertEquals("target", api.instanceType?.value)
            assertEquals(XMakeCallKind.INSTANCE_METHOD, CallClassifier.classify(identifier)?.kind)
            assertFalse(resolution.isUnresolvedCall())
        }
        val missing = identifiers("missing_member").single()
        val resolution = IdentifierResolution(missing, LookupContext.forIdentifier(missing))
        assertNull(resolution.resolve())
        assertNull(CallClassifier.classify(missing))
        assertTrue(resolution.isUnresolvedCall())
    }

    fun testRecoveredModuleMemberDoesNotBecomeAStableReference() = code {
        targetHook(body = """
            import("core.base.json", {alias = "j"})
            j.enco<caret>de
        """)
    }.editor {
        val identifier = identifierAtCaret()
        val call = requireNotNull(CallClassifier.classify(identifier))
        assertEquals(XMakeCallKind.MODULE_CALL, call.kind)
        assertFalse(call.isFromStablePsi)
        assertFalse(IdentifierReferenceQuery.isReferenceCandidate(identifier))
    }
}
