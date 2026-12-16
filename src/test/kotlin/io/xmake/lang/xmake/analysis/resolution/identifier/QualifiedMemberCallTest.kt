package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.identifiers.CallClassifier
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind
import io.xmake.lang.xmake.analysis.scopes.LookupContext

class QualifiedMemberCallTest : XMakeTestCase() {
    fun testDirectoryMembersAreCheckedThroughAliasCaptureAndCopy() {
        publishInstallationWithCoreModules()
        code {
            targetHook(body = """
                local captured = import("core", {alias = "sdk"})
                local saved = sdk
                sdk.base.json.encode({})
                saved.base.json.encode({})
                captured.base.json.encode({})
                sdk.missing.module.bad_alias()
                saved.missing.module.bad_copy()
                captured.missing.module.bad_capture()
                saved.base.json.encode.extra()
            """)
        }.highlighting {
            onlyErrorsAt("bad_alias", "bad_copy", "bad_capture", "extra")
            semanticErrorAt("bad_copy").contains("Unresolved function")
        }
    }

    fun testDynamicAndUnknownReceiversDoNotProveMissingMembers() = code {
        file("mods/dynamic.lua", luaModule("known") + "\ncomputed = make_value()")
        file("mods/bundle/entry.lua", luaModule("greet"))
        targetHook(body = """
            import("mods.dynamic", {alias = "dyn"})
            local saved = dyn
            dyn.computed()
            saved.computed()
            import("mods.bundle")
            local copy = bundle
            bundle.unknown()
            copy.unknown()
            local path = {}
            path.unknown()
            target:name().unknown()
            missing_root.unknown()
        """)
    }.highlighting {
        onlyErrorsAt("missing_root")
        semanticErrorAt("missing_root").contains("Unresolved variable")
    }

    fun testDirectoryEvidenceBelongsToTheValueBeforeRebinding() {
        publishInstallationWithCoreModules()
        code {
            file("localmods/core/entry.lua", luaModule("local_only"))
            targetHook(body = """
                import("core", {alias = "sdk"})
                local saved = sdk
                import("core", {rootdir = "localmods", alias = "sdk"})
                sdk.base.json.not_known()
                saved.base.json.missing()
            """)
        }.highlighting {
            onlyErrorsAt("missing")
            semanticErrorAt("missing").contains("Unresolved function")
        }
    }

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
