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

    fun testOnlyADefiniteOptionMakesSetKindUnavailable() = code {
        """
        set_kind("binary")
        if is_plat("windows") then option("win") end
        set_kind("binary")
        option("feature")
        set_kind("binary")
        """
    }.editor {
        val (root, conditional, definite) = identifiers("set_kind")
        assertScopes(root, description)
        assertNoDiagnostics(root)

        assertScopes(conditional, description, option)
        assertNoDiagnostics(conditional)
        assertNull(LookupContext.forIdentifier(conditional).commonDescriptionApiScopeKind)
        assertNull(conditional.enclosingConfigurationRegion())

        assertScopes(definite, option)
        val error = requireNotNull(IdentifierSemanticQuery.view(definite)).diagnostics.single()
        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, error.kind)
        assertTrue(error.message, error.message.contains("not available"))
    }

    fun testLiteralBranchesKeepOnlyReachableScopes() = code {
        """
        if false then option("skipped") end
        add_deps("base")
        if true then option("first") end
        add_deps("base")
        option_end()
        if nil then target("skipped") elseif true then option("second") end
        add_deps("base")
        """
    }.editor {
        val (skipped, taken, alternative) = identifiers("add_deps")
        assertScopes(skipped, description)
        assertScopes(taken, option)
        assertScopes(alternative, option)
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

    fun testSkippingAnInnerChoiceOfTargetOrOptionKeepsRootApisAvailable() = code {
        """
        if is_plat("windows") then
            if is_arch("x64") then target("app") else option("feature") end
        end
        set_kind("binary")
        target_end()
        if is_plat("linux") then
            if is_arch("x64") then option("debug") else target("lib") end
        end
        set_kind("static")
        """
    }.editor {
        val calls = identifiers("set_kind")
        assertEquals(2, calls.size)
        for (call in calls) {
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

    fun testConditionalTargetEndClearsOnlyThePathThatRunsIt() = code {
        """
        target("app")
        if is_plat("windows") then
            target_end()
            set_kind("binary")
        end
        add_defines("AFTER_IF")
        target_end()
        """
    }.editor {
        val inside = identifiers("set_kind").single()
        assertScopes(inside, description)
        assertNull(inside.enclosingConfigurationRegion())
        assertNoDiagnostics(inside)
        val after = identifiers("add_defines").single()
        assertEquals(target, after.domainState().primaryScope)
        assertScopes(after, description, target)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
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

    fun testConditionalNamespaceEndDoesNotLoseTheAlreadyRestoredTarget() = code {
        """
        target("app")
        namespace("internal")
            option("f")
            if enabled() then namespace_end() end
            set_kind("binary")
        namespace_end()
        set_kind("binary")
        """
    }.editor {
        val (conditional, restored) = identifiers("set_kind")
        val namespace = DomainRoot.Namespace("internal")
        assertEquals(namespace, conditional.domainState().primaryScope.root)
        assertScopes(conditional, target, option.copy(root = namespace))
        assertNoDiagnostics(conditional)
        assertScopes(restored, target)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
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
        assertNull(call.enclosingConfigurationRegion())
        assertTrue(call.containingFile.xmakeScopes().issues.isEmpty())
        assertNoDiagnostics(call)

        val definite = setKindAfter("$prefix\ntarget(\"app\")")
        val configured = LookupContext.forIdentifier(definite)
        assertTrue(configured.allScopes { it.configurationScopeKind == ConfigurationScopeKind.TARGET })
        assertNull(definite.enclosingConfigurationRegion())
        for (context in listOf(view, configured)) {
            val onlyRoot = context.possibleScopes.map { it.root }.distinct().singleOrNull()
            assertTrue(context.toString(), onlyRoot == null || onlyRoot == DomainRoot.Unknown)
        }
        assertNoDiagnostics(definite)
    }

    fun testRepeatedOptionalConfigurationsPreserveTheKnownRootAndSkippedPath() {
        val prefix = (1..100).joinToString("\n") { """if enabled($it) then option("f$it") end""" }
        val call = setKindAfter(prefix)
        assertScopes(call, description, option)
        assertNoDiagnostics(call)
    }

    private fun setKindAfter(prefix: String): LuaIdentifier =
        identifierAtCaret("$prefix\nset_ki<caret>nd(\"binary\")")

    private fun assertScopes(call: LuaIdentifier, vararg scopes: ExecutionScope) {
        val view = LookupContext.forIdentifier(call)
        assertEquals(view.toString(), scopes.toSet(), view.possibleScopes.toSet())
    }

    private fun assertNoDiagnostics(call: LuaIdentifier) {
        val diagnostics = requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics
        assertTrue("${LookupContext.forIdentifier(call)} reported $diagnostics", diagnostics.isEmpty())
    }
}
