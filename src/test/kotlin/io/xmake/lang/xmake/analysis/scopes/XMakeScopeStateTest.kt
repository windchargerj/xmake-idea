package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.DomainState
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

    fun testEofInsideNamespaceKeepsSavedAndCurrentConfigurationsAsNestedRegions() {
        configureXMakeLua(
            """
            target("a")
            namespace("b")
            target("c")
            """.trimIndent()
        )

        val text = myFixture.file.text
        val namespaceStart = text.indexOf("namespace(\"b\")")
        val targetCStart = text.indexOf("target(\"c\")")
        val regions = myFixture.file.xmakeScopes().regions

        val savedTarget = regions.single { it.domain == DomainKind.CONFIGURATION && it.root == DomainRoot.Global }
        assertEquals(0, savedTarget.rangeStartOffset)
        assertEquals(text.length, savedTarget.rangeEndOffset)

        val namespace = regions.single {
            it.domain == DomainKind.DESCRIPTION && it.root == DomainRoot.Namespace("b")
        }
        assertEquals(namespaceStart, namespace.rangeStartOffset)
        assertEquals(text.length, namespace.rangeEndOffset)

        val currentTarget = regions.single {
            it.domain == DomainKind.CONFIGURATION && it.root == DomainRoot.Namespace("b")
        }
        assertEquals(targetCStart, currentTarget.rangeStartOffset)
        assertEquals(text.length, currentTarget.rangeEndOffset)

        val targetA = identifiersNamed("target").first()
        assertEquals(DomainKind.CONFIGURATION, targetA.domainState().primaryScope.domain)
        assertEquals(DomainRoot.Global, targetA.domainState().primaryScope.root)

        val namespaceCall = identifiersNamed("namespace").single()
        assertEquals(DomainKind.DESCRIPTION, namespaceCall.domainState().primaryScope.domain)
        assertEquals(DomainRoot.Namespace("b"), namespaceCall.domainState().primaryScope.root)

        val targetC = identifiersNamed("target").last()
        assertEquals(DomainKind.CONFIGURATION, targetC.domainState().primaryScope.domain)
        assertEquals(DomainRoot.Namespace("b"), targetC.domainState().primaryScope.root)
        assertNoUnmatchedIssues()
    }

    fun testEofInsideNestedNamespacesProjectsEverySavedLayer() {
        configureXMakeLua(
            """
            target("a")
            namespace("outer")
            target("c")
            namespace("inner")
            target("d")
            """.trimIndent()
        )

        val regions = myFixture.file.xmakeScopes().regions
        val outerRoot = DomainRoot.Namespace("outer")
        val innerRoot = DomainRoot.Namespace("inner", outerRoot)
        val states = identifiersNamed("target").map { stateScope(it.domainState()) }
        val namespaceStates = identifiersNamed("namespace").map { stateScope(it.domainState()) }

        assertEquals(DomainKind.CONFIGURATION to DomainRoot.Global, states[0])
        assertEquals(DomainKind.CONFIGURATION to outerRoot, states[1])
        assertEquals(DomainKind.CONFIGURATION to innerRoot, states[2])
        assertEquals(DomainKind.DESCRIPTION to outerRoot, namespaceStates[0])
        assertEquals(DomainKind.DESCRIPTION to innerRoot, namespaceStates[1])

        assertEquals(0, regions.single { it.domain == DomainKind.CONFIGURATION && it.root == DomainRoot.Global }.rangeStartOffset)
        assertEquals(myFixture.file.textLength, regions.single { it.domain == DomainKind.CONFIGURATION && it.root == DomainRoot.Global }.rangeEndOffset)
        assertEquals(myFixture.file.textLength, regions.single { it.domain == DomainKind.DESCRIPTION && it.root == innerRoot }.rangeEndOffset)
        assertNoUnmatchedIssues()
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
        val issues = domainModelOf(file).issues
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

    fun testMismatchedEndClearsCurrentScopeLikeXmake() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                option_end()
                set_k<caret>ind("binary")
            target_end()
            """.trimIndent()
        )

        val issues = domainModelOf(myFixture.file).issues
        assertTrue(
            "expected an issue for the mismatched option_end, got ${issues.map { it.message }}",
            issues.any { it.message.contains("Unmatched 'option_end'") },
        )

        // option_end cleared the target before set_kind.
        val state = identifier.domainState()
        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertEquals(DomainRoot.Global, state.primaryScope.root)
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

    fun testTargetRemainsPossibleAfterAConditionalEnd() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                set_kind("static")
                if helper() then
                    target_end()
                end
                add_defi<caret>nes("STILL_IN_TARGET")
            target_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertNoUnmatchedIssues()
    }

    fun testMaybeBranchOpenedScopeRemainsPossibleAfterBranch() {
        val identifier = identifierAtCaret(
            """
            if is_arch("arm") then
                target("conditional")
                    set_kind("binary")
            end
                add_defi<caret>nes("ARM_ONLY")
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

        val state = identifier.domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertNoUnmatchedIssues()
    }

    fun testMaybeBranchShowsItsOwnPossibleScopeInsideItself() {
        val inside = identifierAtCaret(
            """
            if helper() then
                target("maybe")
                    set_k<caret>ind("binary")
                target_end()
            end
            """.trimIndent()
        )

        val insideState = inside.domainState()
        assertEquals(DomainKind.CONFIGURATION, insideState.primaryScope.domain)
        assertEquals(ConfigurationScopeKind.TARGET, insideState.primaryScope.configurationScopeKind)
        assertNoUnmatchedIssues()
    }

    fun testOpenBranchRegionStopsBeforeElseifAndResumesAfterIf() {
        configureXMakeLua(
            """
            if first() then
                target("conditional")
                inside()
            elseif second() then
                sibling()
            else
                fallback()
            end
            after_if()
            target_end()
            """.trimIndent()
        )

        val model = domainModelOf(myFixture.file)
        for (name in listOf("inside", "after_if")) {
            assertEquals(ConfigurationScopeKind.TARGET, model.stateAt(findIdentifier(name).textOffset).primaryScope.configurationScopeKind)
        }
        for (name in listOf("second", "sibling", "fallback")) {
            val offset = findIdentifier(name).textOffset
            assertEquals(DomainKind.DESCRIPTION, model.stateAt(offset).primaryScope.domain)
            assertNull(model.enclosingConfigurationRegion(offset))
        }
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
            restored()
            target_end()
            namespace_end()
            """.trimIndent()
        )

        val outer = DomainRoot.Namespace("outer")
        val cleared = findIdentifier("cleared").domainState()
        assertEquals(DomainKind.DESCRIPTION to outer, stateScope(cleared))
        val temporary = findIdentifier("temporary").domainState()
        assertEquals(ConfigurationScopeKind.OPTION, temporary.primaryScope.configurationScopeKind)
        assertEquals(DomainRoot.Namespace("temporary", outer), temporary.primaryScope.root)
        for (name in listOf("inherited", "restored")) {
            val state = findIdentifier(name).domainState()
            assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
            assertEquals(outer, state.primaryScope.root)
        }
        assertNoUnmatchedIssues()
    }

    fun testDifferentPossibleConfigurationsHaveNoUniqueKindInEitherBranchOrder() {
        for ((first, second) in listOf("target" to "option", "option" to "target")) {
            configureXMakeLua(
                """
                if choose() then
                    $first("one")
                    add_deps("shared")
                else
                    $second("two")
                    add_deps("shared")
                end
                add_deps("shared")
                target_end()
                cleared()
                """.trimIndent()
            )

            val calls = identifiersNamed("add_deps")
            val resolvedApis = calls.map { callee ->
                val view = LookupContext.forIdentifier(callee)
                IdentifierResolution(callee, view).resolve()?.api
            }
            val target = ConfigurationScopeKind.TARGET
            val option = ConfigurationScopeKind.OPTION
            val expectedKinds = if (first == "target") listOf(target, option, null) else listOf(option, target, null)
            assertEquals(expectedKinds, resolvedApis.map { it?.configurationScopeKind })
            assertNull(resolvedApis.last())

            val merged = calls.last().domainState()
            assertEquals(DomainKind.CONFIGURATION, merged.primaryScope.domain)
            assertNull(merged.primaryScope.configurationScopeKind)
            val configuration = merged.lookupView.primary as ExecutionScope.Configuration
            assertEquals(setOf(target, option), configuration.possibleKinds)
            assertEquals(DomainKind.DESCRIPTION, findIdentifier("cleared").domainState().primaryScope.domain)
            assertNoUnmatchedIssues()
        }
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
        val model = domainModelOf(file)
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
        assertEquals(DomainRoot.Namespace("outer"), findIdentifier("after_if").domainState().primaryScope.root)
        assertEquals(DomainRoot.Global, findIdentifier("outside").domainState().primaryScope.root)
        assertNoUnmatchedIssues()
    }

    fun testSkippableNamespaceEndDoesNotCloseTheNamespaceAtTheJoin() {
        configureXMakeLua(
            """
            namespace("outer")
            if choose() then namespace_end() end
            after_if()
            namespace_end()
            """.trimIndent()
        )
        assertEquals(DomainRoot.Namespace("outer"), findIdentifier("after_if").domainState().primaryScope.root)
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

        val issues = domainModelOf(myFixture.file).issues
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

    private fun stateScope(state: DomainState): Pair<DomainKind, DomainRoot> = state.primaryScope.domain to state.primaryScope.root

    private fun domainModelOf(file: PsiFile): FileScope =
        file.xmakeScopes()

    private fun assertNoUnmatchedIssues() {
        val issues = domainModelOf(myFixture.file).issues
        assertTrue(
            "expected no scope pairing issues, got ${issues.map(DescriptionScopeIssue::message)}",
            issues.none { it.message.contains("Unmatched") },
        )
    }
}
