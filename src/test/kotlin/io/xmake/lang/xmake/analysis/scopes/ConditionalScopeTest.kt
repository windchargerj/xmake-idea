package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

class ConditionalScopeTest : XMakeTestCase() {
    private val description = ExecutionScope.Description()
    private val target = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET))
    private val option = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.OPTION))
    private val targetOrOption = ExecutionScope.Configuration(
        setOf(ConfigurationScopeKind.TARGET, ConfigurationScopeKind.OPTION)
    )

    fun testOnlyADefiniteOptionMakesSetKindUnavailable() {
        val root = setKindAfter("")
        assertScopes(root, description)
        assertNoDiagnostics(root)

        val definite = setKindAfter("""option("f")""")
        assertScopes(definite, option)
        val error = requireNotNull(IdentifierSemanticQuery.view(definite)).diagnostics.single()
        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, error.kind)
        assertTrue(error.message, error.message.contains("not available"))

        val conditional = setKindAfter("""if is_plat("windows") then option("f") end""")
        assertNoDiagnostics(conditional)
        assertScopes(conditional, description, option)
        assertNull(LookupContext.forIdentifier(conditional).commonDescriptionApiScopeKind)
        assertNull(conditional.enclosingConfigurationRegion())
    }

    fun testLiteralBranchesKeepOnlyReachableScopes() {
        assertScopes(setKindAfter("""if false then option("f") end"""), description)
        assertScopes(setKindAfter("""if true then option("f") end"""), option)
        assertScopes(setKindAfter("""if nil then target("x") elseif true then option("f") end"""), option)
    }

    fun testClosingAnOptionOnOnePathRestoresRootApisOnThatPath() {
        val call = setKindAfter(
            """
            option("f")
            if enabled() then option_end() end
            """.trimIndent()
        )
        assertScopes(call, description, option)
        assertNoDiagnostics(call)
    }

    fun testCompletionAtEndOfConditionalCanStillSeeTheRoot() {
        val file = configureXMakeLua("""if enabled() then option("f") end""")
        val view = LookupContext.at(file, file.textLength).forCompletion()
        assertEquals(setOf(description, option), view.possibleScopes.toSet())
    }

    fun testBranchOrderDoesNotChangeWhichConfigurationOrRootIsPossible() {
        for ((first, second) in listOf("target" to "option", "option" to "target")) {
            val call = setKindAfter(
                """
                if outer() then
                    if choose() then $first("one") else $second("two") end
                end
                """.trimIndent()
            )
            assertScopes(call, description, targetOrOption)
            assertNull(LookupContext.forIdentifier(call).primary.configurationScopeKind)
            assertNoDiagnostics(call)
        }
    }

    fun testConditionalNamespaceKeepsBothParentsWhenEnteringTheNextConfiguration() {
        val call = setKindAfter(
            """
            if enabled() then namespace("nested") end
            target("app")
            """.trimIndent()
        )
        assertScopes(call, target, target.copy(root = DomainRoot.Namespace("nested")))
        assertNull(call.enclosingConfigurationRegion())
        assertNoDiagnostics(call)
    }

    fun testClearedConfigurationIsHiddenWithinTheBranchThatClosedIt() {
        val call = identifierAtCaret(
            """
            target("app")
            if enabled() then
                target_end()
                set_ki<caret>nd("binary")
            end
            """.trimIndent()
        )
        assertScopes(call, description)
        assertNull(call.enclosingConfigurationRegion())
        assertNoDiagnostics(call)
    }

    fun testNamespaceEndRestoresTheConfigurationSavedOnEachPath() {
        val call = setKindAfter(
            """
            target("app")
            namespace("outer")
            option("f")
            if enabled() then namespace("inner") end
            namespace_end()
            """.trimIndent()
        )
        assertScopes(call, target, option.copy(root = DomainRoot.Namespace("outer")))
        assertNoDiagnostics(call)
    }

    fun testConditionalNamespaceEndDoesNotLoseTheAlreadyRestoredTarget() {
        val prefix = """
            target("app")
            namespace("internal")
            option("f")
            if enabled() then namespace_end() end
        """.trimIndent()
        val call = setKindAfter(prefix)
        assertScopes(call, target, option.copy(root = DomainRoot.Namespace("internal")))
        assertNoDiagnostics(call)

        val afterEnd = setKindAfter("$prefix\nnamespace_end()")
        assertScopes(afterEnd, target)
        assertTrue(afterEnd.containingFile.xmakeScopes().issues.isEmpty())
    }

    fun testLocalFunctionsPropagateAllPathsThroughAnotherCaller() {
        val call = identifierAtCaret(
            """
            local function configure()
                set_ki<caret>nd("binary")
            end
            local function delegate()
                configure()
            end
            if is_plat("windows") then option("f") end
            delegate()
            """.trimIndent()
        )
        assertScopes(call, description, option)
        assertNoDiagnostics(call)
    }

    fun testSkippingAnEntryInsideALocalFunctionPreservesItsCallersConfiguration() {
        val call = identifierAtCaret(
            """
            local function configure()
                set_ki<caret>nd("binary")
            end
            local function delegate()
                if enabled() then option("f") end
                configure()
            end
            target("app")
            delegate()
            """.trimIndent()
        )
        assertScopes(call, targetOrOption)
        assertNoDiagnostics(call)
    }

    fun testHookIsScriptInEveryPossibleNamespace() {
        val call = identifierAtCaret(
            """
            if enabled() then namespace("internal") end
            target("app")
            on_load(function (t)
                im<caret>port("core.base.json")
            end)
            """.trimIndent()
        )
        assertScopes(call, ExecutionScope.Script(), ExecutionScope.Script(DomainRoot.Namespace("internal")))
    }

    fun testConfigurationCallInsideAScriptDoesNotChangeItsCallbackDomain() {
        val call = identifierAtCaret(
            """
            target("app")
            on_load(function (t)
                target("inner", function ()
                    im<caret>port("core.base.json")
                end)
            end)
            """.trimIndent()
        )
        assertScopes(call, ExecutionScope.Script())
    }

    fun testManyOptionalNamespacesKeepQueriesConservativeAndAllowANewConfiguration() {
        val prefix = (1..60).joinToString("\n") { """if enabled($it) then namespace("n$it") end""" }
        val call = setKindAfter("$prefix\nnamespace_end()")
        val view = LookupContext.forIdentifier(call)
        assertTrue(view.anyScope { it.isDescription })
        assertTrue(view.allScopes { it.root == DomainRoot.Unknown })
        assertTrue(call.containingFile.xmakeScopes().issues.isEmpty())
        assertNoDiagnostics(call)

        val definite = setKindAfter("$prefix\ntarget(\"app\")")
        assertScopes(definite, target.copy(root = DomainRoot.Unknown))
        assertNoDiagnostics(definite)
    }

    fun testRepeatedOptionalConfigurationsPreserveTheKnownRootAndSkippedPath() {
        val prefix = (1..100).joinToString("\n") { """if enabled($it) then option("f$it") end""" }
        val call = setKindAfter(prefix)
        assertScopes(call, description, option)
        assertNoDiagnostics(call)
    }

    private fun setKindAfter(prefix: String): LuaIdentifier =
        identifierAtCaret(prefix + "\n" + """set_ki<caret>nd("binary")""")

    private fun assertScopes(call: LuaIdentifier, vararg scopes: ExecutionScope) {
        val view = LookupContext.forIdentifier(call)
        assertEquals(view.toString(), scopes.toSet(), view.possibleScopes.toSet())
    }

    private fun assertNoDiagnostics(call: LuaIdentifier) {
        val diagnostics = requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics
        assertTrue("${LookupContext.forIdentifier(call)} reported $diagnostics", diagnostics.isEmpty())
    }
}
