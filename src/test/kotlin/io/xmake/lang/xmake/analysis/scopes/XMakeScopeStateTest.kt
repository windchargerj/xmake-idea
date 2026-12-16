package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue

/**
 * The scope state of a description file: the one current configuration scope xmake keeps,
 * the namespaces that save and restore it, and what ends or replaces it.
 */
class XMakeScopeStateTest : XMakeTestCase() {

    fun testNestedConfigurationInCallbackDoesNotPopNamespace() {
        val identifier = identifierAtCaret(
            """
            namespace("b")
                target("one", function()
                    option("fast", {showmenu = true})
                end)
                target("lib")
                set_k<caret>ind("phony")
            namespace_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertEquals(DomainRoot.Namespace("b"), state.primaryScope.root)
        assertNoUnmatchedIssues()
    }

    fun testNamespaceSavesAndRestoresCurrentConfiguration() {
        val identifier = identifierAtCaret(
            """
            target("a")
                set_kind("static")
            namespace("b")
                target("c")
                    set_kind("shared")
                target_end()
            namespace_end()
            set_k<caret>ind("phony")
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertEquals(DomainRoot.Global, state.primaryScope.root)
        assertEquals("a", DomainRegionCalls.declaredName(requireNotNull(DomainRegionCalls.opening(myFixture.file, state.region))))
        assertNoUnmatchedIssues()
    }

    fun testEveryNamespaceAndItsSavedTargetExtendToTheUnclosedEndOfFile() = code {
        """
        target("a")
        namespace("outer")
            target("c")
            namespace("inner")
                target("d")
        """
    }.editor {
        val outer = DomainRoot.Namespace("outer")
        val inner = DomainRoot.Namespace("inner", outer)
        val target = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET))
        val expected = listOf(
            target,
            ExecutionScope.Description(outer),
            target.copy(root = outer),
            ExecutionScope.Description(inner),
            target.copy(root = inner),
        )
        val openings = identifiers("target", "namespace")
        assertEquals(expected, openings.map { it.domainState().primaryScope })
        for (opening in openings) {
            val region = opening.domainState().region
            assertEquals(opening.textOffset, region.rangeStartOffset)
            assertEquals(file.textLength, region.rangeEndOffset)
        }
        assertEquals(target.copy(root = inner), file.domainStateAt(file.textLength).primaryScope)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
    }

    fun testUnclosedNamespaceInPlainFunctionStaysInsideTheBody() {
        configureXMakeLua(
            """
            local function configure()
                namespace("inner")
                add_defines("HELPER")
            end
            target("outer")
                configure()
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val addDefines = identifiersNamed("add_defines").single()
        val configureCalls = identifiersNamed("configure").filter { it.textOffset > addDefines.textOffset }
        assertEquals(1, configureCalls.size)
        val configure = configureCalls.single()
        val bodyState = addDefines.domainState()
        assertEquals(DomainKind.DESCRIPTION, bodyState.primaryScope.domain)
        assertEquals(DomainRoot.Namespace("inner"), bodyState.primaryScope.root)

        val callState = configure.domainState()
        assertEquals(DomainKind.CONFIGURATION, callState.primaryScope.domain)
        assertEquals(DomainRoot.Global, callState.primaryScope.root)
        assertNoUnmatchedIssues()
    }

    fun testSelfClosingNamespaceCallbackThatEndsItselfKeepsTheRestoredTarget() {
        configureXMakeLua(
            """
            target("a")
                set_kind("static")
            namespace("b", function()
                namespace_end()
            end)
            set_kind("phony")
            """.trimIndent()
        )

        val state = identifiersNamed("set_kind").last().domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertEquals(DomainRoot.Global, state.primaryScope.root)
        assertNoUnmatchedIssues()
    }

    fun testCallbackNamespaceRestoresEnclosingConfiguration() {
        val identifier = identifierAtCaret(
            """
            target("a")
                set_kind("static")
            namespace("b", function ()
                target("c")
                    set_kind("shared")
                target_end()
            end)
            set_k<caret>ind("phony")
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertEquals(DomainRoot.Global, state.primaryScope.root)
        assertNoUnmatchedIssues()
    }

    fun testTableEntryReplacesTheTargetAndReturnsToTheRoot() {
        val identifier = identifierAtCaret(
            """
            target("one")
                option("fast", {showmenu = true})
                add_defi<caret>nes("ROOT_LEVEL")
            target_end()
            """.trimIndent()
        )

        // The option's table body closes its scope, and the entry call replaced the target
        // scope when it ran, so xmake writes the define at the root.
        val state = identifier.domainState()
        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertEquals(DomainRoot.Global, state.primaryScope.root)

        val replacedTargetRegion = myFixture.file.xmakeScopes().regions
            .singleOrNull { it.domain == DomainKind.CONFIGURATION && it.configurationScopeKind == ConfigurationScopeKind.TARGET }
        assertNotNull(replacedTargetRegion)
        assertTrue(replacedTargetRegion!!.rangeEndOffset!! < identifier.textOffset)
    }

    fun testEntryWithLiteralSecondArgumentStaysOpen() {
        val identifier = identifierAtCaret(
            """
            target("demo", "with-info")
                set_k<caret>ind("binary")
            target_end()
            """.trimIndent()
        )

        // A second argument that is neither a table nor a function leaves the scope open, as
        // xmake treats any such value.
        val state = identifier.domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertNoUnmatchedIssues()
    }

    fun testThirdArgumentFunctionCannotEndTheTarget() {
        val file = configureXMakeLua(
            """
            target("demo", true, function() target_end() end)
            set_kind("binary")
            target_end()
            """.trimIndent()
        )
        val body = PsiTreeUtil.findChildrenOfType(file, LuaFunctionBody::class.java).single()
        assertTrue(XMakeCallbackRoles.of(body, emptyList()) is XMakeCallbackRole.PlainFunction)
        val state = findIdentifier("set_kind").domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertEquals(0, state.region.rangeStartOffset)
        assertEquals(file.textLength, state.region.rangeEndOffset)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
    }

    fun testEntryWithDynamicNameOpensWithoutIssue() {
        val identifier = identifierAtCaret(
            """
            local name = "demo"
            target(name)
                set_k<caret>ind("binary")
            target_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertNoUnmatchedIssues()
    }

    fun testLocalFunctionCalledInCallbackTakesCallbackScope() {
        configureXMakeLua(
            """
            local function configure()
                add_defines("HELPER")
            end
            target("demo", function ()
                configure()
                set_kind("binary")
            end)
            """.trimIndent()
        )

        val addDefines = findIdentifier("add_defines")
        val setKind = findIdentifier("set_kind")
        assertEquals(DomainKind.CONFIGURATION, addDefines.domainState().primaryScope.domain)
        assertEquals(DomainKind.CONFIGURATION, setKind.domainState().primaryScope.domain)
        assertNoUnmatchedIssues()
    }

    fun testUnreachableBranchEndDoesNotClearAScopeOrReportAnIssue() {
        val identifier = identifierAtCaret(
            """
            target("demo")
            if false then
                target_end()
                option_end()
            end
            set_k<caret>ind("binary")
            target_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertNoUnmatchedIssues()
    }

    fun testLoopThatMayBeSkippedKeepsTheEnclosingTargetPossible() {
        val identifier = identifierAtCaret(
            """
            target("demo")
            while is_plat("windows") do
                target_end()
                break
            end
            set_k<caret>ind("binary")
            target_end()
            """.trimIndent()
        )

        val target = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET))
        val state = identifier.domainState()
        assertEquals(target, state.primaryScope)
        assertEquals(setOf(ExecutionScope.Description(), target), state.lookupView.possibleScopes.toSet())
        assertNoUnmatchedIssues()
    }

    fun testOpenBranchRegionStopsBeforeElseifAndResumesAfterIf() = code {
        """
        if first() then
            target("conditional")
            set_kind("binary")
        elseif second() then
            sibling()
        else
            fallback()
        end
        add_defines("AFTER_IF")
        target_end()
        """
    }.editor {
        val target = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET))
        val inside = identifiers("set_kind").single()
        assertEquals(listOf(target), inside.domainState().lookupView.possibleScopes)
        for (name in listOf("second", "sibling", "fallback")) {
            val call = identifiers(name).single()
            assertEquals(name, ExecutionScope.Description(), call.domainState().primaryScope)
            assertNull(call.enclosingConfigurationRegion())
        }
        val after = identifiers("add_defines").single().domainState()
        assertEquals(target, after.primaryScope)
        assertEquals(setOf(ExecutionScope.Description(), target), after.lookupView.possibleScopes.toSet())
        assertNoUnmatchedIssues()
    }

    fun testMaybeBranchesStartInTheSameEnclosingNamespaceAndConfiguration() {
        configureXMakeLua(
            """
            namespace("outer")
            target("original")
            if first() then
                target_end()
                cleared()
                namespace("temporary")
                option("inner")
                temporary()
            else
                inherited()
            end
            after_if()
            target_end()
            namespace_end()
            """.trimIndent()
        )

        val outer = DomainRoot.Namespace("outer")
        val cleared = findIdentifier("cleared").domainState()
        assertEquals(ExecutionScope.Description(outer), cleared.primaryScope)
        val temporary = ExecutionScope.Configuration(
            setOf(ConfigurationScopeKind.OPTION),
            DomainRoot.Namespace("temporary", outer),
        )
        val original = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET), outer)
        assertEquals(temporary, findIdentifier("temporary").domainState().primaryScope)
        assertEquals(original, findIdentifier("inherited").domainState().primaryScope)
        val after = findIdentifier("after_if").domainState()
        assertEquals(original, after.primaryScope)
        assertEquals(setOf(original, temporary), after.lookupView.possibleScopes.toSet())
        assertNoUnmatchedIssues()
    }

    fun testAddDepsResolvesInEachBranchButIsAmbiguousAfterTheJoin() = code {
        """
        if is_plat("windows") then
            target("one")
            add_deps("shared")
        else
            option("two")
            add_deps("shared")
        end
        add_deps("shared")
        target_end()
        set_project("demo")
        if is_plat("linux") then
            option("three")
            add_deps("shared")
        else
            target("four")
            add_deps("shared")
        end
        add_deps("shared")
        target_end()
        set_version("1.0")
        """
    }.editor {
        val target = ConfigurationScopeKind.TARGET
        val option = ConfigurationScopeKind.OPTION
        val calls = identifiers("add_deps")
        assertEquals(6, calls.size)
        fun resolve(call: LuaIdentifier) = IdentifierResolution(call, LookupContext.forIdentifier(call)).resolve()?.api

        val orders = listOf(listOf(target, option), listOf(option, target))
        for ((branchCalls, expected) in calls.chunked(3).zip(orders)) {
            val (first, second, after) = branchCalls
            assertEquals(expected, listOf(first, second).map { resolve(it)?.configurationScopeKind })
            assertNull(resolve(after))
            val merged = after.domainState().primaryScope
            assertEquals(ExecutionScope.Configuration(setOf(target, option)), merged)
            assertNull(merged.configurationScopeKind)
        }
        for (name in listOf("set_project", "set_version")) {
            assertEquals(ExecutionScope.Description(), identifiers(name).single().domainState().primaryScope)
        }
        assertNoUnmatchedIssues()
    }

    fun testExhaustiveBranchesBothClosingOuterScopeLeaveItClosed() {
        configureXMakeLua(
            """
            target("before")
            if choose() then
                target_end()
            else
                target_end()
            end
            after_if()
            """.trimIndent()
        )

        assertEquals(DomainKind.DESCRIPTION, findIdentifier("after_if").domainState().primaryScope.domain)
        assertNoUnmatchedIssues()
    }

    fun testExhaustiveNamespaceEndsRestoreTheSavedTargetAtTheJoin() {
        val file = configureXMakeLua(
            """
            target("saved")
            namespace("inner")
            option("local")
            if choose() then
                namespace_end()
                restored()
            else
                inherited()
                namespace_end()
            end
            set_kind("binary")
            target_end()
            namespace_end()
            """.trimIndent()
        )
        val model = file.xmakeScopes()
        val inherited = findIdentifier("inherited").domainState()
        assertEquals(DomainRoot.Namespace("inner"), inherited.primaryScope.root)
        assertEquals(ConfigurationScopeKind.OPTION, inherited.primaryScope.configurationScopeKind)
        for (name in listOf("restored", "set_kind")) {
            val state = findIdentifier(name).domainState()
            assertEquals(name, DomainRoot.Global, state.primaryScope.root)
            assertEquals(name, ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        }
        val saved = findIdentifier("set_kind").domainState()
        assertEquals(0, saved.region.rangeStartOffset)
        assertEquals(file.text.lastIndexOf("namespace_end"), model.issues.single().location?.rangeStartOffset)
    }

    fun testNestedBranchesCloseOnlyTheNamespaceLayersEveryPathEnds() {
        configureXMakeLua(
            """
            namespace("outer")
            namespace("inner")
            if first() then
                if second() then namespace_end() else namespace_end() end
                namespace_end()
            elseif true then
                namespace_end()
            end
            after_if()
            namespace_end()
            outside()
            """.trimIndent()
        )
        val after = findIdentifier("after_if").domainState().lookupView
        assertEquals(DomainRoot.Namespace("outer"), after.primary.root)
        val roots = after.possibleScopes.map { it.root }.toSet()
        assertEquals(setOf(DomainRoot.Global, DomainRoot.Namespace("outer")), roots)
        assertEquals(DomainRoot.Global, findIdentifier("outside").domainState().primaryScope.root)
        assertNoUnmatchedIssues()
    }

    fun testNestedMaybeRestoresOuterIssueSuppressionUntilTheWholeBranchEnds() {
        configureXMakeLua(
            """
            if outer() then
                if inner() then
                    option_end()
                end
                namespace_end()
                target(nil)
            end
            rule_end()
            """.trimIndent()
        )

        val issues = myFixture.file.xmakeScopes().issues
        assertEquals(1, issues.size)
        assertEquals(findIdentifier("rule_end").textOffset, issues.single().location?.rangeStartOffset)
    }

    private fun findIdentifier(name: String): LuaIdentifier =
        PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .first { it.text == name }

    private fun identifiersNamed(name: String): List<LuaIdentifier> =
        PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .filter { it.text == name }
            .sortedBy { it.textOffset }

    private fun assertNoUnmatchedIssues() {
        val issues = myFixture.file.xmakeScopes().issues
        assertTrue(
            "expected no scope pairing issues, got ${issues.map(DescriptionScopeIssue::message)}",
            issues.none { it.message.contains("Unmatched") },
        )
    }
}
