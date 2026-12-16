package io.xmake.lang.xmake.analysis.identifiers

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.names.classification.CallSource
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.NameResolutionIssue
import io.xmake.lang.xmake.analysis.names.classification.LuaIdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.ScopeCallKind
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind

/**
 * Plugin-local Lua symbol classification coverage.
 *
 * These tests guard the repository's own identifier-kind model,
 * independent of xmake's public documentation.
 */
class IdentifierClassificationAnalyzerTest : XMakeTestCase() {

    fun testTargetInsideAnUncalledHelperDoesNotInheritTheDescriptionScope() = code {
        """
        local function unused()
            target("nested")
        end
        target("app")
        """
    }.editor {
        val (nested, topLevel) = identifiers("target")
        assertFalse(IdentifierFacts.forElement(nested).call?.kind is ScopeCallKind)
        assertEquals(ScopeCallKind.CONFIGURATION_DOMAIN_ENTRY, IdentifierFacts.forElement(topLevel).classificationKind)
    }

    fun testClassifiesResolvedLocalVariableUsage() {
        assertClassificationAtCaret(
            """
            local value = 1
            local copy = val<caret>ue
            """.trimIndent(),
            LuaIdentifierKind.LOCAL_VARIABLE
        )
    }

    fun testClassifiesResolvedParameterUsage() {
        assertClassificationAtCaret(
            """
            local function greet(name)
                local copy = na<caret>me
            end
            """.trimIndent(),
            LuaIdentifierKind.PARAMETER
        )
    }

    fun testClassifiesResolvedGenericForVariableUsage() {
        assertClassificationAtCaret(
            """
            for _, name in ipairs({"pthread", "dl"}) do
                local copy = na<caret>me
            end
            """.trimIndent(),
            LuaIdentifierKind.LOCAL_VARIABLE
        )
    }

    fun testClassifiesGotoLabelReference() {
        assertClassificationAtCaret(
            """
            goto do<caret>ne
            ::done::
            """.trimIndent(),
            LuaIdentifierKind.LABEL
        )
    }

    fun testClassifiesQualifiedFunctionDeclarationName() {
        assertClassificationAtCaret(
            """
            local mod = {}
            function mod.fo<caret>o()
            end
            """.trimIndent(),
            LuaIdentifierKind.FUNCTION_DECLARATION
        )
    }

    fun testClassifiesLocalFunctionCall() {
        val analysis = factsAtCaret(
            """
            local function greet()
            end
            gre<caret>et()
            """.trimIndent()
        )

        assertEquals(LuaIdentifierKind.FUNCTION_CALL, analysis.classificationKind)
    }

    fun testClassifiesImportedCallableAsXMakeOverlayFunctionCall() {
        myFixture.addFileToProject(
            "modules/corepack.lua",
            """
            function json()
            end
            """.trimIndent()
        )
        val analysis = factsAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("modules.corepack.json")
                    js<caret>on()
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(XMakeCallKind.FUNCTION_CALL, analysis.classificationKind)
    }

    fun testImportedModuleValueResolvesWithoutACallClassification() {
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

        val facts = IdentifierFacts.forElement(identifier)

        assertEquals(null, facts.nameIssue)
        assertNull(facts.classificationKind)
        assertNull(facts.call)
    }

    fun testClassifiesEditorRecoveryLocalFunctionCallHeadAsNonStableFact() {
        val identifier = identifierAtCaret(
            """
            local function greet()
            end
            gre<caret>et
            """.trimIndent()
        )

        val facts = IdentifierFacts.forElement(identifier)
        assertNull(facts.classificationKind)
        assertEquals(CallSource.EDITOR_RECOVERY, facts.call?.source)
        assertFalse(IdentifierReferenceQuery.isReferenceCandidate(identifier))
    }

    fun testDoesNotClassifyFunctionReferenceAsDeclaration() {
        val identifier = identifierAtCaret(
            """
            local function greet()
            end
            local callback = gre<caret>et
            """.trimIndent()
        )

        val analysis = IdentifierFacts.forElement(identifier)
        assertNull(analysis.classificationKind)
        assertEquals(null, analysis.nameIssue)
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
            XMakeCallKind.MODULE_CALL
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
            XMakeCallKind.MODULE_CALL
        )
    }

    fun testBareCallsCannotBorrowAnInstanceOrModuleMemberFromTheCatalog() {
        for (name in listOf("name", "encode")) {
            assertNameIssueAtCaret(
                """
                target("demo")
                    on_load(function (target)
                        local value = <caret>$name()
                    end)
                target_end()
                """.trimIndent(),
                NameResolutionIssue.UNRESOLVED_FUNCTION,
            )
        }
    }

    fun testUnloadedProjectDescriptionLeavesOnlyTheGlobalCallInDoubt() {
        publishRuntimeApiTypes(projectDescriptionLoaded = false)
        code {
            """
            missing_api()
            path.missing_api()
            """
        }.editor {
            val (global, member) = identifiers("missing_api")
            assertNull(IdentifierFacts.forElement(global).nameIssue)
            assertEquals(NameResolutionIssue.UNRESOLVED_FUNCTION, IdentifierFacts.forElement(member).nameIssue)
            assertNull(IdentifierReferenceQuery.resolve(member))
        }
    }

    fun testMissingMemberCannotBorrowAGlobalOrAnotherModulesFunction() {
        for (name in listOf("print", "encode")) {
            assertNameIssueAtCaret(
                """
                target("demo")
                    on_load(function (target)
                        local value = path.<caret>$name()
                    end)
                target_end()
                """.trimIndent(),
                NameResolutionIssue.UNRESOLVED_FUNCTION,
            )
        }
    }

    fun testCallClassificationUsesTheLastExecutedWrite() {
        myFixture.addFileToProject("inc/xmake.lua", "function helper() end")
        code {
            """
            helper = 42
            includes("inc")
            helper()
            helper = 17
            helper()
            """
        }.editor {
            val names = identifiers("helper")
            assertEquals(4, names.size)
            val first = IdentifierFacts.forElement(names[1])
            assertEquals(LuaIdentifierKind.FUNCTION_CALL, first.classificationKind)
            val last = IdentifierFacts.forElement(names.last())
            assertNull(last.classificationKind)
            assertNull(last.nameIssue)
            assertNull(last.call)
        }
    }

    fun testKnownModuleMemberCallTypoIsUnresolvedFunction() {
        assertNameIssueAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local p = path
                    p.joi<caret>n_typo("src", "main.c")
                end)
            target_end()
            """.trimIndent(),
            NameResolutionIssue.UNRESOLVED_FUNCTION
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
            XMakeCallKind.INSTANCE_METHOD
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
            LuaIdentifierKind.TABLE_FIELD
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
        assertNameIssueAtCaret(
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
            null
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
            LuaIdentifierKind.TABLE_FIELD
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

        assertNull(IdentifierFacts.forElement(identifier).call)
    }

    fun testClassifiesTableFieldAccess() {
        assertClassificationAtCaret(
            """
            local ctx = { value = 1 }
            local copy = ctx.va<caret>lue
            """.trimIndent(),
            LuaIdentifierKind.TABLE_FIELD
        )
    }

    fun testClassifiesUnresolvedVariable() {
        assertNameIssueAtCaret(
            """
            local bad = miss<caret>ing
            """.trimIndent(),
            NameResolutionIssue.UNRESOLVED_VARIABLE
        )
    }

    private fun assertClassificationAtCaret(code: String, expectedKind: IdentifierKind?) {
        assertEquals(expectedKind, factsAtCaret(code).classificationKind)
    }

    private fun assertNameIssueAtCaret(code: String, expectedIssue: NameResolutionIssue?) {
        val identifier = identifierAtCaret(code)

        assertEquals(expectedIssue, IdentifierFacts.forElement(identifier).nameIssue)
    }

    private fun factsAtCaret(code: String) =
        IdentifierFacts.forElement(identifierAtCaret(code))
}
