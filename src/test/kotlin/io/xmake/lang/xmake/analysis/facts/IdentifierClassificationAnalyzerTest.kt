package io.xmake.lang.xmake.analysis.facts

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxKind
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysisSource
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierResolutionStatus
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceQuery
import io.xmake.lang.xmake.catalog.api.DomainKind

/**
 * Plugin-local Lua symbol classification coverage.
 *
 * These tests guard the repository's own identifier-kind model,
 * independent of xmake's public documentation.
 */
class IdentifierClassificationAnalyzerTest : XMakeTestCase() {

    fun testDescriptionScopeCallGateLimitsToDescriptionAndConfigurationDomains() {
        assertTrue(
            XMakeCallableClassificationAnalyzer.allowsDescriptionScopeCallClassification(DomainKind.DESCRIPTION)
        )
        assertTrue(
            XMakeCallableClassificationAnalyzer.allowsDescriptionScopeCallClassification(DomainKind.CONFIGURATION)
        )
        listOf(DomainKind.SCRIPT, DomainKind.UNKNOWN).forEach { currentScope ->
            assertFalse(
                XMakeCallableClassificationAnalyzer.allowsDescriptionScopeCallClassification(currentScope)
            )
        }
    }

    fun testClassifiesResolvedLocalVariableUsage() {
        assertClassificationAtCaret(
            """
            local value = 1
            local copy = val<caret>ue
            """.trimIndent(),
            LuaHostIdentifierClassification.LOCAL_VARIABLE
        )
    }

    fun testClassifiesResolvedParameterUsage() {
        assertClassificationAtCaret(
            """
            local function greet(name)
                local copy = na<caret>me
            end
            """.trimIndent(),
            LuaHostIdentifierClassification.PARAMETER
        )
    }

    fun testClassifiesResolvedGenericForVariableUsage() {
        assertClassificationAtCaret(
            """
            for _, name in ipairs({"pthread", "dl"}) do
                local copy = na<caret>me
            end
            """.trimIndent(),
            LuaHostIdentifierClassification.LOCAL_VARIABLE
        )
    }

    fun testClassifiesGotoLabelReference() {
        assertClassificationAtCaret(
            """
            goto do<caret>ne
            ::done::
            """.trimIndent(),
            LuaHostIdentifierClassification.LABEL
        )
    }

    fun testClassifiesQualifiedFunctionDeclarationName() {
        assertClassificationAtCaret(
            """
            local mod = {}
            function mod.fo<caret>o()
            end
            """.trimIndent(),
            LuaHostIdentifierClassification.FUNCTION_DECLARATION
        )
    }

    fun testClassifiesLocalFunctionCall() {
        val analysis = classificationAtCaret(
            """
            local function greet()
            end
            gre<caret>et()
            """.trimIndent()
        )

        assertEquals(LuaHostIdentifierClassification.FUNCTION_CALL, analysis.classificationKind)
    }

    fun testClassifiesImportedCallableAsXMakeOverlayFunctionCall() {
        myFixture.addFileToProject(
            "modules/corepack.lua",
            """
            function json()
            end
            """.trimIndent()
        )
        val analysis = classificationAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("modules.corepack.json")
                    js<caret>on()
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(XMakeOverlayIdentifierClassification.FUNCTION_CALL, analysis.classificationKind)
    }

    fun testImportedSyntheticFactsRemainResolvedWithoutDeclarationPayload() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    local encoder = js<caret>on
                end)
            target_end()
            """.trimIndent()
        )

        val classification = IdentifierAnalysisEntry.forElement(identifier)
        val facts = IdentifierAnalysisEntry.forElement(identifier)

        assertEquals(IdentifierResolutionStatus.RESOLVED, classification.resolutionStatus)
        assertEquals(IdentifierResolutionStatus.RESOLVED, facts.resolutionStatus)
        assertNull(classification.classificationKind)
        assertNull(facts.classificationKind)
    }

    fun testClassifiesEditorRecoveryLocalFunctionCallHeadAsNonStableFact() {
        val identifier = identifierAtCaret(
            """
            local function greet()
            end
            gre<caret>et
            """.trimIndent()
        )

        assertNull(IdentifierAnalysisEntry.forElement(identifier).classificationKind)
        assertEquals(CallAnalysisSource.EDITOR_RECOVERY, CallableClassificationAnalyzer.classify(identifier)?.source)
        assertFalse(IdentifierReferenceQuery.semantics(identifier).isReferenceCandidate)
    }

    fun testDoesNotClassifyFunctionReferenceAsDeclaration() {
        val identifier = identifierAtCaret(
            """
            local function greet()
            end
            local callback = gre<caret>et
            """.trimIndent()
        )

        val analysis = IdentifierAnalysisEntry.forElement(identifier)
        assertNull(analysis.classificationKind)
        assertEquals(IdentifierResolutionStatus.RESOLVED, analysis.resolutionStatus)
    }

    fun testClassifiesDefaultBoundImportModuleCall() {
        assertClassificationAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.enc<caret>ode({})
                end)
            target_end()
            """.trimIndent(),
            XMakeOverlayIdentifierClassification.MODULE_CALL
        )
    }

    fun testClassifiesAliasedModuleFunctionCall() {
        assertClassificationAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local p = path
                    p.jo<caret>in("src", "main.c")
                end)
            target_end()
            """.trimIndent(),
            XMakeOverlayIdentifierClassification.MODULE_CALL
        )
    }

    fun testKnownModuleMemberCallTypoIsUnresolvedFunction() {
        assertResolutionStatusAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local p = path
                    p.joi<caret>n_typo("src", "main.c")
                end)
            target_end()
            """.trimIndent(),
            IdentifierResolutionStatus.UNRESOLVED_FUNCTION
        )
    }

    fun testClassifiesAliasedVerifiedHookReceiverAsInstanceMethodCall() {
        assertClassificationAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local t = target
                    t:a<caret>dd("defines", "DEBUG")
                end)
            target_end()
            """.trimIndent(),
            XMakeOverlayIdentifierClassification.INSTANCE_METHOD
        )
    }

    fun testKeepsFunctionReturnedModuleCallConservative() {
        assertClassificationAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local function get_path()
                        return path
                    end
                    local p = get_path()
                    p.jo<caret>in("src", "main.c")
                end)
            target_end()
            """.trimIndent(),
            LuaHostIdentifierClassification.TABLE_FIELD
        )
    }

    fun testDoesNotClassifyFunctionReturnedUnknownReceiverAsInstanceMethodCall() {
        assertClassificationAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local function get_target()
                        return target
                    end
                    local t = get_target()
                    t:a<caret>dd("defines", "DEBUG")
                end)
            target_end()
            """.trimIndent(),
            null
        )
    }

    fun testUnknownReceiverMemberCallTypoIsNotUnresolvedFunction() {
        assertResolutionStatusAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local function get_path()
                        return path
                    end
                    local p = get_path()
                    p.joi<caret>n_typo("src", "main.c")
                end)
            target_end()
            """.trimIndent(),
            IdentifierResolutionStatus.RESOLVED
        )
    }

    fun testDoesNotClassifyMemberReferenceAssignmentAsEditorRecoveryCallHead() {
        assertClassificationAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local joiner = path.jo<caret>in
                end)
            target_end()
            """.trimIndent(),
            LuaHostIdentifierClassification.TABLE_FIELD
        )
    }

    /** A member call is answered by its member resolution alone: a member that shares its name
     *  with an entry of the scope is not read as that entry. */
    fun testAMemberCallNamedLikeAScopeEntryIsNotReadAsThatEntry() {
        val identifier = identifierAtCaret(
            """
            local helper = {}
            helper.tar<caret>get("demo")
            """.trimIndent()
        )

        assertNull(
            XMakeCallableClassificationAnalyzer.analyzeDirectCall(identifier, LuaCallSyntaxKind.MemberCall),
        )
    }

    fun testClassifiesTableFieldAccess() {
        assertClassificationAtCaret(
            """
            local ctx = { value = 1 }
            local copy = ctx.va<caret>lue
            """.trimIndent(),
            LuaHostIdentifierClassification.TABLE_FIELD
        )
    }

    fun testClassifiesUnresolvedVariable() {
        assertResolutionStatusAtCaret(
            """
            local bad = miss<caret>ing
            """.trimIndent(),
            IdentifierResolutionStatus.UNRESOLVED_VARIABLE
        )
    }

    private fun assertClassificationAtCaret(code: String, expectedKind: IdentifierClassificationKind?) {
        assertEquals(expectedKind, classificationAtCaret(code).classificationKind)
    }

    private fun assertResolutionStatusAtCaret(code: String, expectedStatus: IdentifierResolutionStatus) {
        val identifier = identifierAtCaret(code)

        assertEquals(expectedStatus, IdentifierAnalysisEntry.forElement(identifier).resolutionStatus)
    }

    private fun classificationAtCaret(code: String) =
        IdentifierAnalysisEntry.forElement(identifierAtCaret(code))
}
