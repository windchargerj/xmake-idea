package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.imports.lookup.ImportScanRoot
import io.xmake.lang.xmake.analysis.imports.lookup.PsiImportScanRootQuery
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import org.junit.Assert.assertNotEquals

class PsiDomainContextQueryTest : XMakeTestCase() {

    fun testMismatchedEndReportsTheCurrentScopeAndClearsItAfterTheCall() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                optio<caret>n_end()
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val issues = identifier.domainState().issues
        assertHasIssue(issues, "Unmatched")
        assertDomain(identifier, DomainKind.CONFIGURATION)
        assertDomain(findFunctionCallIdentifier("set_kind"), DomainKind.DESCRIPTION)
    }

    fun testIssuesReportUnmatchedNamespaceEndWithoutLeavingGlobalScope() {
        val identifier = identifierAtCaret(
            """
            name<caret>space_end()
            add_defines("GLOBAL")
            """.trimIndent()
        )

        val issues = identifier.domainState().issues
        assertHasIssue(issues, "Unmatched")
        assertDomain(identifier, DomainKind.DESCRIPTION)
    }

    fun testNamespaceEndClosesNamespaceAfterImplicitTargetEnd() {
        val identifier = identifierAtCaret(
            """
            namespace("test")
                target("hello")
                    add_files("src/*.c")
            namespace<caret>_end()
            """.trimIndent()
        )

        val issues = identifier.domainState().issues
        assertNoIssue(issues, "Unmatched")
        assertDomain(identifier, DomainKind.DESCRIPTION)
    }

    fun testEofKeepsConfigurationScopeOpenWithoutUnclosedIssue() {
        run {
            val identifier = identifierAtCaret(
                """
                target("demo")
                    set_kind("binary")
                    add_fi<caret>les("src/*.c")
                """.trimIndent()
            )

            val issues = domainModelOf(myFixture.file).issues
            assertNoIssue(issues, "Unclosed")
            assertDomain(identifier, DomainKind.CONFIGURATION)
        }

        run {
            configureXMakeLua(
                """
                target("demo")
                    set_kind("binary")
                <caret>
                """.trimIndent()
            )

            val state = myFixture.file.domainStateAt(myFixture.caretOffset)
            val issues = domainModelOf(myFixture.file).issues

            assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
            assertNoIssue(issues, "Unclosed")
        }
    }

    /** xmake loads a description whose namespace is left open: it names the targets from the
     *  namespace still open, and says nothing. */
    fun testEofKeepsNamespaceScopeOpenWithoutUnclosedIssue() {
        run {
            identifierAtCaret(
                """
                namespace("test")
                    add_defi<caret>nes("NS")
                """.trimIndent()
            )

            val issues = domainModelOf(myFixture.file).issues
            assertNoIssue(issues, "Unclosed")
        }

        run {
            configureXMakeLua(
                """
                namespace("test")
                    add_defines("NS")
                <caret>
                """.trimIndent()
            )

            val state = myFixture.file.domainStateAt(myFixture.caretOffset)
            val issues = domainModelOf(myFixture.file).issues

            assertTrue(state.primaryScope.root is DomainRoot.Namespace)
            assertNoIssue(issues, "Unclosed")
        }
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
        assertNoIssue(domainModelOf(myFixture.file).issues, "Unmatched")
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
        assertNoIssue(domainModelOf(myFixture.file).issues, "Unmatched")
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
        val issues = domainModelOf(file).issues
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
            domainModelOf(file).issues.map { it.message }
        )
        assertDomain(findFunctionCallIdentifier("set_project"), DomainKind.DESCRIPTION)
        val state = findFunctionCallIdentifier("set_kind").domainState()
        assertEquals(ConfigurationScopeKind.TARGET, state.primaryScope.configurationScopeKind)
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
        val region = requireNotNull(targetEnd.enclosingConfigurationRegion())

        assertHasIssue(identifier.domainState().issues, "name must not be empty")
        assertEquals(DomainEvidenceSource.RECOVERED, region.evidenceSource)
        assertNoIssue(targetEnd.domainState().issues, "Unmatched")
    }

    fun testNamespaceEndRestoresConfigurationDomainFromBeforeNamespace() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                namespace("inner")
                    add_defines("NS")
                namespace_end()
                add_fi<caret>les("src/*.c")
            target_end()
            """.trimIndent()
        )

        assertDomain(identifier, DomainKind.CONFIGURATION)
    }

    fun testFunctionNamespaceRestoresGlobalScopeAfterStatement() {
        fun assertOutsideTargetReturnsToGlobal(code: String) {
            val identifier = identifierAtCaret(code.trimIndent())
            val state = identifier.domainState()
            val issues = domainModelOf(myFixture.file).issues

            assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
            assertEquals(DomainRoot.Global, state.primaryScope.root)
            assertNoIssue(issues, "Unclosed")
        }

        assertOutsideTargetReturnsToGlobal(
            """
            namespace("test", function ()
                target("inside")
            end)
            tar<caret>get("outside")
            """
        )
        assertOutsideTargetReturnsToGlobal(
            """
            namespace("test", function ()
                local options = {}
                target("inside")
            end)
            tar<caret>get("outside")
            """
        )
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
        val issues = domainModelOf(myFixture.file).issues

        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertTrue(state.primaryScope.root is DomainRoot.Namespace)
        assertNoIssue(namespaceEnd.domainState().issues, "Unmatched")
        assertNoIssue(issues, "Unclosed")
    }

    fun testFunctionNamespaceBodyStaysInDescriptionDomain() {
        val identifier = identifierAtCaret(
            """
            namespace("test", function ()
                set_<caret>project("inside")
            end)
            """.trimIndent()
        )

        val state = identifier.domainState()

        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertTrue(state.primaryScope.root is DomainRoot.Namespace)
    }

    fun testEnclosingConfigurationRegionTracksCurrentScopeOnly() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    add_de<caret>fines("DEMO")
                end)
            target_end()
            target("other")
                on_load(function (target)
                    add_defines("OTHER")
                end)
            target_end()
            """.trimIndent()
        )

        val identifiers = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .filter { it.text == "add_defines" }
            .sortedBy { it.textOffset }

        val demoRegion = requireNotNull(identifiers.first().enclosingConfigurationRegion())
        val otherRegion = requireNotNull(identifiers.last().enclosingConfigurationRegion())

        assertEquals(DomainKind.CONFIGURATION, demoRegion.domain)
        assertEquals(DomainKind.CONFIGURATION, otherRegion.domain)
        assertNotEquals(demoRegion.location?.rangeStartOffset, otherRegion.location?.rangeStartOffset)
    }

    fun testScriptSearchRootReturnsCurrentHookBlock() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                end)
                on_config(function (target)
                    option.showm<caret>enu()
                end)
            target_end()
            """.trimIndent()
        )

        val searchRoot = PsiImportScanRootQuery.rootAt(identifier)
        val searchRootText = searchRoot.textInFixture()

        assertFalse(searchRoot.isFileRoot)
        assertTrue(requireNotNull(searchRoot.location.rangeSpan).contains(identifier.textOffset))
        assertTrue(searchRootText.contains("option.showmenu"))
        assertFalse(searchRootText.contains("import(\"core.base.json\")"))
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

    fun testScriptSearchRootFallsBackToFileOutsideScriptScope() {
        val identifier = identifierAtCaret(
            """
            tar<caret>get("demo")
                on_load(function (target)
                end)
            target_end()
            """.trimIndent()
        )

        val searchRoot = PsiImportScanRootQuery.rootAt(identifier)

        assertTrue(searchRoot.isFileRoot)
        assertEquals(myFixture.file.textRange.startOffset, searchRoot.rangeStartOffset)
        assertEquals(myFixture.file.textRange.endOffset, searchRoot.rangeEndOffset)
    }

    private fun domainModelOf(file: PsiFile): FileScope =
        file.xmakeScopes()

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
