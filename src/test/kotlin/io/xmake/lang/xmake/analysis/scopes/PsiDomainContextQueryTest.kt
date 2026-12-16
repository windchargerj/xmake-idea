package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.imports.lookup.ImportScanRoot
import io.xmake.lang.xmake.analysis.imports.lookup.PsiImportScanRootQuery
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue

class PsiDomainContextQueryTest : XMakeTestCase() {

    fun testMismatchedEndReportsTheCurrentScopeAndClearsItAfterTheCall() = code {
        """
        target("demo")
            option_end()
        set_kind("binary")
        target_end()
        """
    }.editor {
        val close = identifiers("option_end").single()
        val state = close.domainState()
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        val issue = state.issues.single()
        assertEquals(DescriptionScopeIssue.Severity.ERROR, issue.severity)
        assertTrue(issue.message, issue.message.contains("Unmatched 'option_end'"))
        val location = requireNotNull(issue.location)
        assertEquals(file.xmakeScopes().fileIdentity, location.fileIdentity)
        assertEquals(close.textRange.startOffset, location.rangeStartOffset)
        assertEquals(close.textRange.endOffset, location.rangeEndOffset)
        val after = identifiers("set_kind").single().domainState()
        assertEquals(ExecutionScope.Description(), after.primaryScope)
        assertTrue(after.issues.isEmpty())
        val finalEnd = identifiers("target_end").single()
        assertHasIssue(finalEnd.domainState().issues, "Unmatched 'target_end'")
        assertEquals(
            listOf(close.textOffset, finalEnd.textOffset),
            file.xmakeScopes().issues.map { it.location?.rangeStartOffset }
        )
    }

    fun testIssuesReportUnmatchedNamespaceEndWithoutLeavingGlobalScope() {
        val identifier = identifierAtCaret(
            """
            name<caret>space_end()
            add_defines("GLOBAL")
            """.trimIndent()
        )

        val issues = identifier.domainState().issues
        assertHasIssue(issues, "Unmatched 'namespace_end'")
        assertEquals(ExecutionScope.Description(), identifier.domainState().primaryScope)
        assertEquals(ExecutionScope.Description(), findFunctionCallIdentifier("add_defines").domainState().primaryScope)
    }

    fun testTrailingBlankLineRemainsInTheOpenTarget() = code {
        """
        target("demo")
            set_kind("binary")
        <caret>
        """
    }.editor {
        val expected = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET))
        assertEquals(ExecutionScope.Description(), LookupContext.forIdentifier(identifiers("target").single()).primary)
        assertEquals(expected, identifiers("set_kind").single().domainState().primaryScope)
        assertEquals(expected, file.domainStateAt(caretOffset).primaryScope)
        assertEquals(expected, LookupContext.at(file, file.textLength).primary)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
    }

    fun testNamespaceCanRemainOpenAtEndOfFile() = code {
        """
        namespace("test")
            add_defines("NS")
        <caret>
        """
    }.editor {
        val expected = ExecutionScope.Description(DomainRoot.Namespace("test"))
        assertEquals(expected, identifiers("add_defines").single().domainState().primaryScope)
        assertEquals(expected, file.domainStateAt(caretOffset).primaryScope)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
    }

    fun testTableOnlyStructuralEntryDoesNotOpenConfigurationDomain() {
        val identifier = identifierAtCaret(
            """
            target {
                name = "demo",
                kind = "binary"
            }
            set_ki<caret>nd("binary")
            """.trimIndent()
        )
        val target = findFunctionCallIdentifier("target")

        assertHasIssue(target.domainState().issues, "name must be a string")
        assertDomain(identifier, DomainKind.DESCRIPTION)
    }

    fun testShadowedStructuralCallDoesNotOpenConfigurationDomain() {
        val identifier = identifierAtCaret(
            """
            local target = function(name) end
            target("demo")
            set_ki<caret>nd("binary")
            """.trimIndent()
        )

        assertDomain(identifier, DomainKind.DESCRIPTION)
        assertNoIssue(myFixture.file.xmakeScopes().issues, "Unmatched")
    }

    fun testMemberStructuralCallDoesNotOpenConfigurationDomain() {
        val identifier = identifierAtCaret(
            """
            local obj = {}
            obj.target("demo")
            set_ki<caret>nd("binary")
            """.trimIndent()
        )

        assertDomain(identifier, DomainKind.DESCRIPTION)
        assertNoIssue(myFixture.file.xmakeScopes().issues, "Unmatched")
    }

    fun testMemberOnLoadCallbackIsNotAScriptScope() {
        val identifier = identifierAtCaret(
            """
            local obj = {}
            obj.on_load(function()
                set_ki<caret>nd("binary")
            end)
            """.trimIndent()
        )

        assertDomain(identifier, DomainKind.DESCRIPTION)
    }

    fun testDynamicTableWrapperTargetNameOpensConfigurationDomain() {
        val identifier = identifierAtCaret(
            """
            target(({ name = "demo" }).name)
                set_ki<caret>nd("binary")
            target_end()
            """.trimIndent()
        )
        val target = findFunctionCallIdentifier("target")
        val targetEnd = findFunctionCallIdentifier("target_end")

        assertDomain(identifier, DomainKind.CONFIGURATION)
        assertNoIssue(target.domainState().issues, "name must be a string")
        assertNoIssue(targetEnd.domainState().issues, "Unmatched")
    }

    fun testZeroArgumentEntriesSelectTheirKindRootAndMatchTheirEnds() {
        val file = configureXMakeLua(
            """
            target()
                set_kind("binary")
            target_end()
            namespace("ns")
                option( -- no name
                )
                set_showmenu(true)
                option_end()
            namespace_end()
            """.trimIndent()
        )
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
        fun assertRoot(scopeKind: ConfigurationScopeKind, root: DomainRoot, vararg names: String) {
            for (name in names) {
                val state = findFunctionCallIdentifier(name).domainState()
                assertEquals(name, DomainKind.CONFIGURATION, state.primaryScope.domain)
                assertEquals(name, scopeKind, state.primaryScope.configurationScopeKind)
                assertEquals(name, root, state.primaryScope.root)
                assertEquals(name, DomainEvidenceSource.PARSED, state.region.evidenceSource)
            }
        }
        assertRoot(ConfigurationScopeKind.TARGET, DomainRoot.Global, "target", "set_kind", "target_end")
        assertRoot(ConfigurationScopeKind.OPTION, DomainRoot.Namespace("ns"), "option", "set_showmenu", "option_end")
    }

    fun testExplicitNilIsInvalidAndDoesNotReplaceTheCurrentConfiguration() {
        val file = configureXMakeLua(
            """
            target(nil)
            set_project("root")
            target("demo")
            option(nil)
            set_kind("binary")
            target_end()
            """.trimIndent()
        )
        assertEquals(
            listOf("target() name must be a string.", "option() name must be a string."),
            file.xmakeScopes().issues.map { it.message }
        )
        assertDomain(findFunctionCallIdentifier("set_project"), DomainKind.DESCRIPTION)
        val state = findFunctionCallIdentifier("set_kind").domainState()
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
        assertEquals(state.lookupView, LookupContext.forIdentifier(findFunctionCallIdentifier("option")))
        assertEquals(file.text.indexOf("target(\"demo\")"), state.region.rangeStartOffset)
    }

    fun testEmptyTargetNameUsesRecoveryRegion() {
        val identifier = identifierAtCaret(
            """
            tar<caret>get("")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )
        val targetEnd = findFunctionCallIdentifier("target_end")
        val end = targetEnd.domainState()
        assertEquals(end.region, targetEnd.enclosingConfigurationRegion())

        assertHasIssue(identifier.domainState().issues, "name must not be empty")
        assertEquals(ExecutionScope.Description(), LookupContext.forIdentifier(identifier).primary)
        assertEquals(ConfigurationScopeKind.TARGET, end.primaryScope.configurationScopeKind)
        assertEquals(DomainEvidenceSource.RECOVERED, end.region.evidenceSource)
        assertNoIssue(end.issues, "Unmatched")
    }

    fun testDynamicTableWrapperFunctionDoesNotSelfCloseNamespace() {
        val identifier = identifierAtCaret(
            """
            namespace("test", make_specs({ cb = function() end }))
                add_de<caret>fines("NS_ROOT")
            namespace_end()
            """.trimIndent()
        )
        val namespaceEnd = findFunctionCallIdentifier("namespace_end")

        val state = identifier.domainState()
        val issues = myFixture.file.xmakeScopes().issues

        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertTrue(state.primaryScope.root is DomainRoot.Namespace)
        assertNoIssue(namespaceEnd.domainState().issues, "Unmatched")
        assertNoIssue(issues, "Unclosed")
    }

    fun testEachHookStillBelongsToItsOwnTarget() = code {
        """
        target("demo")
            on_load(function (t) print(t) end)
        target_end()
        target("other")
            on_load(function (t) print(t) end)
        target_end()
        """
    }.editor {
        val names = identifiers("print").map { call ->
            val region = requireNotNull(call.enclosingConfigurationRegion())
            assertEquals(ConfigurationScopeKind.TARGET, region.configurationScopeKind)
            DomainRegionCalls.declaredName(requireNotNull(DomainRegionCalls.opening(file, region)))
        }
        assertEquals(listOf("demo", "other"), names)
    }

    fun testImportsAreScopedToTheirOwnHookAndOtherwiseToTheFile() = code {
        """
        target("demo")
            on_load(function (t)
                import("core.base.json")
            end)
            on_config(function (t)
                print(t:name())
            end)
        target_end()
        """
    }.editor {
        val fileRoot = PsiImportScanRootQuery.rootAt(identifiers("target").single())
        assertTrue(fileRoot.isFileRoot)
        assertEquals(0, fileRoot.rangeStartOffset)
        assertEquals(file.textLength, fileRoot.rangeEndOffset)

        val load = PsiImportScanRootQuery.rootAt(identifiers("import").single())
        val method = identifiers("name").single()
        val config = PsiImportScanRootQuery.rootAt(method)
        assertFalse(load.isFileRoot)
        assertTrue(load.textInFixture().contains("core.base.json"))
        assertFalse(config.isFileRoot)
        assertTrue(requireNotNull(config.location.rangeSpan).contains(method.textOffset))
        assertTrue(config.textInFixture().contains("t:name()"))
        assertFalse(config.textInFixture().contains("core.base.json"))

        val roots = PsiImportScanRootQuery.scanEntries(file).map { it.root }
        assertEquals(setOf(fileRoot, load, config), roots.toSet())
        assertEquals(1, roots.count { it.isFileRoot })
        val fileIdentity = file.xmakeScopes().fileIdentity
        assertTrue(roots.all { it.location.fileIdentity == fileIdentity })
    }

    fun testScriptRootUsesInnermostFunctionBlock() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local outer_only = true
                    local function helper()
                        local inner_only = true
                        im<caret>port("core.base.json")
                    end
                end)
            target_end()
            """.trimIndent()
        )

        val searchRoot = PsiImportScanRootQuery.rootAt(identifier)

        assertFalse(searchRoot.isFileRoot)
        assertTrue(searchRoot.textInFixture().contains("inner_only"))
        assertFalse(searchRoot.textInFixture().contains("outer_only"))
    }

    fun testScriptSearchRootKeepsStructuralFunctionBodyInsideHookAsScript() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local outer_only = true
                    target("inner", function ()
                        local inner_only = true
                        set_ki<caret>nd("binary")
                    end)
                end)
            target_end()
            """.trimIndent()
        )

        val searchRoot = PsiImportScanRootQuery.rootAt(identifier)
        val searchRootText = searchRoot.textInFixture()

        assertFalse(searchRoot.isFileRoot)
        assertTrue(requireNotNull(searchRoot.location.rangeSpan).contains(identifier.textOffset))
        assertTrue(searchRootText.contains("inner_only"))
        assertFalse(searchRootText.contains("outer_only"))
    }

    private fun findFunctionCallIdentifier(name: String): LuaIdentifier =
        PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .first { it.text == name }

    private fun ImportScanRoot.textInFixture(): String =
        myFixture.file.text.substring(
            requireNotNull(rangeStartOffset),
            requireNotNull(rangeEndOffset)
        )

    private fun assertHasIssue(issues: List<DescriptionScopeIssue>, messageFragment: String) {
        assertTrue(
            "Expected scope issue containing '$messageFragment', got ${issues.map { it.message }}",
            issues.any { it.message.contains(messageFragment) }
        )
    }

    private fun assertNoIssue(issues: List<DescriptionScopeIssue>, messageFragment: String) {
        assertTrue(
            "Did not expect scope issue containing '$messageFragment', got ${issues.map { it.message }}",
            issues.none { it.message.contains(messageFragment) }
        )
    }

    private fun assertDomain(element: PsiElement, expected: DomainKind) {
        assertEquals(expected, element.domainState().primaryScope.domain)
    }
}
