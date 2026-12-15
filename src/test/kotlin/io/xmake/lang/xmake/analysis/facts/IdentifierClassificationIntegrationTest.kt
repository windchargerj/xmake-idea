package io.xmake.lang.xmake.analysis.facts

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysisSource
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.StructuralIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.project.language.XMakeApis

/**
 * Tests the repository's identifier analysis model through the real type-inference
 * and analyzer entry points.
 *
 * These assertions cover stable type inference and identifier kinds
 * on the precise-only analysis baseline.
 */
class IdentifierClassificationIntegrationTest : XMakeTestCase() {

    fun testInfersAliasedVerifiedHookParameterType() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function (target)
                        local t = target
                        local copy = <caret>t
                    end)
                target_end()
            """.trimIndent()
        )

        assertEquals(XMakeType.Instance(InstanceType("target")), IdentifierTypeInference.inferType(identifier, PsiApiLookupContext.forIdentifier(identifier)))
    }

    fun testClassifiesAliasedVerifiedHookReceiverAsInstanceMethod() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function (target)
                        local t = target
                        t:a<caret>dd("defines", "DEBUG")
                    end)
                target_end()
            """.trimIndent()
        )

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertEquals(XMakeOverlayIdentifierClassification.INSTANCE_METHOD, analysis.classificationKind)
    }

    fun testClassifiesDescriptionApiCall() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    after_bu<caret>ild(function (target)
                    end)
                target_end()
            """.trimIndent()
        )

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertEquals(XMakeOverlayIdentifierClassification.DESCRIPTION_API_CALL, analysis.classificationKind)
    }

    fun testClassifiesConfigurationDomainEnd() {
        val identifier = identifierAtCaret(
            """
                option("demo")
                    set_default(false)
                option_<caret>end()
            """.trimIndent()
        )

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertEquals(StructuralIdentifierClassification.CONFIGURATION_DOMAIN_END, analysis.classificationKind)
    }

    fun testClassifiesNamespaceEntry() {
        val identifier = identifierAtCaret(
            """
                name<caret>space("demo")
                    target("hello")
                        set_kind("binary")
                namespace_end()
            """.trimIndent()
        )

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertEquals(StructuralIdentifierClassification.NAMESPACE_ENTRY, analysis.classificationKind)
    }

    fun testClassifiesNamespaceEnd() {
        val identifier = identifierAtCaret(
            """
                namespace("demo")
                    target("hello")
                        set_kind("binary")
                namespace_<caret>end()
            """.trimIndent()
        )

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertEquals(StructuralIdentifierClassification.NAMESPACE_END, analysis.classificationKind)
    }

    fun testClassifiesScriptBuiltinApiCall() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    after_build(function (target)
                        im<caret>port("core.base.json", {alias = "j"})
                    end)
                target_end()
            """.trimIndent()
        )

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertEquals(XMakeOverlayIdentifierClassification.SCRIPT_BUILTIN_FUNCTION_CALL, analysis.classificationKind)
    }

    fun testDirectModuleFunctionCallIsStableFact() {
        val identifier = identifierAtCaret(
            """
                local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )

        val callable = requireNotNull(CallableClassificationAnalyzer.classify(identifier))
        assertEquals(CallAnalysisSource.STABLE_PSI, callable.source)
        assertEquals(XMakeOverlayIdentifierClassification.MODULE_CALL, callable.kind)
    }

    fun testImportedCoreQualifiedModuleFunctionCallIsStableFact() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function (target)
                        import("core")
                        core.base.json.en<caret>code({})
                    end)
                target_end()
            """.trimIndent()
        )

        val callable = requireNotNull(CallableClassificationAnalyzer.classify(identifier))
        assertEquals(CallAnalysisSource.STABLE_PSI, callable.source)
        assertEquals(XMakeOverlayIdentifierClassification.MODULE_CALL, callable.kind)
    }

    fun testRootDirImportedLocalModuleFunctionCallClassifiesAsModuleCall() {
        myFixture.addFileToProject(
            "modules/hello3.lua",
            """
            function greet()
            end
            """.trimIndent()
        )
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function (target)
                        import("hello3", {rootdir = "modules"})
                        hello3.gr<caret>eet()
                    end)
                target_end()
            """.trimIndent()
        )

        val callable = requireNotNull(CallableClassificationAnalyzer.classify(identifier))
        assertEquals(CallAnalysisSource.STABLE_PSI, callable.source)
        assertEquals(XMakeOverlayIdentifierClassification.MODULE_CALL, callable.kind)

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertEquals(XMakeOverlayIdentifierClassification.MODULE_CALL, analysis.classificationKind)
    }

    fun testQualifiedModuleFunctionRejectsNonMatchingQualifiedShapes() {
        fun assertNotModuleCall(call: String) {
            val identifier = identifierAtCaret(
                """
                    target("demo")
                        on_load(function (target)
                            import("core")
                            $call
                        end)
                    target_end()
                """.trimIndent()
            )

            val callable = CallableClassificationAnalyzer.classify(identifier)
            assertNotSame(XMakeOverlayIdentifierClassification.MODULE_CALL, callable?.kind)
        }

        assertNotModuleCall("core.base.json.encode.ex<caret>tra({})")
        assertNotModuleCall("core.missing.module.en<caret>code({})")
    }

    fun testFunctionReferenceProducesNoCallAnalysis() {
        val identifier = identifierAtCaret(
            """
                local function greet()
                end
                local callback = gre<caret>et
            """.trimIndent()
        )

        assertNull(CallableClassificationAnalyzer.classify(identifier))
    }

    fun testKeepsMemberReferenceAssignmentAsTableField() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    on_load(function (target)
                        local joiner = path.jo<caret>in
                    end)
                target_end()
            """.trimIndent()
        )

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertEquals(LuaHostIdentifierClassification.TABLE_FIELD, analysis.classificationKind)
    }

    fun testTopLevelTargetAfterHookRemainsConfigurationDomainEntry() {
        val identifier = identifierAtCaret(
            """
                target("one")
                    after_build(function (target)
                        print(target:name())
                    end)
                tar<caret>get("two")
                    set_kind("binary")
                target_end()
            """.trimIndent()
        )

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertEquals(StructuralIdentifierClassification.CONFIGURATION_DOMAIN_ENTRY, analysis.classificationKind)
    }

    fun testQualifiedTargetCallDoesNotClassifyAsStructural() {
        val identifier = identifierAtCaret(
            """
                local api = {}
                api.tar<caret>get("demo")
            """.trimIndent()
        )

        val callable = CallableClassificationAnalyzer.classify(identifier)
        assertFalse(callable?.kind is StructuralIdentifierClassification)
    }

    fun testBareTargetRecoveryHeadClassifiesAsNonStableStructuralFact() {
        val identifier = identifierAtCaret("tar<caret>get")

        val callable = requireNotNull(CallableClassificationAnalyzer.classify(identifier))
        assertEquals(StructuralIdentifierClassification.CONFIGURATION_DOMAIN_ENTRY, callable.kind)
        assertEquals(CallAnalysisSource.EDITOR_RECOVERY, callable.source)
        assertFalse(callable.isStableFact)
    }

    fun testIncompleteMemberTargetRecoveryDoesNotClassifyAsStructural() {
        val identifier = identifierAtCaret(
            """
                local api = {}
                api.tar<caret>get
            """.trimIndent()
        )

        val callable = CallableClassificationAnalyzer.classify(identifier)
        assertFalse(callable?.kind is StructuralIdentifierClassification)
    }

    fun testLocalTargetShadowSuppressesStructuralClassification() {
        val identifier = identifierAtCaret(
            """
                local target = {}
                tar<caret>get("demo")
            """.trimIndent()
        )

        val callable = CallableClassificationAnalyzer.classify(identifier)
        assertFalse(callable?.kind is StructuralIdentifierClassification)
    }

    fun testScriptTargetCallDoesNotClassifyAsStructural() {
        val identifier = identifierAtCaret(
            """
                target("demo")
                    after_build(function (target)
                        tar<caret>get("nested")
                    end)
                target_end()
            """.trimIndent()
        )

        val callable = CallableClassificationAnalyzer.classify(identifier)
        assertFalse(callable?.kind is StructuralIdentifierClassification)
    }

    fun testTargetClassificationDoesNotRequireCatalogEntry() {
        publishXMakeApis(XMakeApis())
        val identifier = identifierAtCaret("tar<caret>get(\"demo\")")

        val callable = requireNotNull(CallableClassificationAnalyzer.classify(identifier))
        assertEquals(StructuralIdentifierClassification.CONFIGURATION_DOMAIN_ENTRY, callable.kind)
    }

}
