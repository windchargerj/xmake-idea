package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.imports.lookup.ImportScanRoot
import io.xmake.lang.xmake.analysis.imports.lookup.PsiImportScanRootQuery
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import org.junit.Assert.assertNotEquals

class PsiDomainContextQueryTest : XMakeTestCase() {

    fun testIssuesReportMismatchedScopeEndWithoutDroppingCurrentScope() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                optio<caret>n_end()
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val issues = PsiDomainContextQuery.stateAt(identifier).issues
        assertHasIssue(issues, "Unmatched")
        assertDomain(identifier, DomainKind.CONFIGURATION)
    }

    fun testIssuesReportUnmatchedNamespaceEndWithoutLeavingGlobalScope() {
        val identifier = identifierAtCaret(
            """
            name<caret>space_end()
            add_defines("GLOBAL")
            """.trimIndent()
        )

        val issues = PsiDomainContextQuery.stateAt(identifier).issues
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

        val issues = PsiDomainContextQuery.stateAt(identifier).issues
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

            val issues = domainModelOf(myFixture.file).fileScope.issues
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

            val state = PsiDomainContextQuery.stateAt(myFixture.file, myFixture.caretOffset)
            val issues = domainModelOf(myFixture.file).fileScope.issues

            assertEquals(DomainKind.CONFIGURATION, state.domain)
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

            val issues = domainModelOf(myFixture.file).fileScope.issues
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

            val state = PsiDomainContextQuery.stateAt(myFixture.file, myFixture.caretOffset)
            val issues = domainModelOf(myFixture.file).fileScope.issues

            assertTrue(state.root is DomainRoot.Namespace)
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

        assertHasIssue(PsiDomainContextQuery.stateAt(target).issues, "name must be a string")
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
        assertNoIssue(domainModelOf(myFixture.file).fileScope.issues, "Unmatched")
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
        assertNoIssue(domainModelOf(myFixture.file).fileScope.issues, "Unmatched")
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
        assertNoIssue(PsiDomainContextQuery.stateAt(target).issues, "name must be a string")
        assertNoIssue(PsiDomainContextQuery.stateAt(targetEnd).issues, "Unmatched")
    }

    fun testMissingTargetNameReportsEntryIssueAndRecoversMatchingEnd() {
        val identifier = identifierAtCaret(
            """
            tar<caret>get()
                set_kind("binary")
            target_end()
            """.trimIndent()
        )
        val targetEnd = findFunctionCallIdentifier("target_end")

        assertHasIssue(PsiDomainContextQuery.stateAt(identifier).issues, "requires a name")
        assertNoIssue(PsiDomainContextQuery.stateAt(targetEnd).issues, "Unmatched")
        assertDomain(targetEnd, DomainKind.CONFIGURATION)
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
        val region = requireNotNull(PsiDomainContextQuery.enclosingConfigurationRegion(targetEnd))

        assertHasIssue(PsiDomainContextQuery.stateAt(identifier).issues, "name must not be empty")
        assertEquals(DomainEvidenceSource.RECOVERED, region.evidenceSource)
        assertNoIssue(PsiDomainContextQuery.stateAt(targetEnd).issues, "Unmatched")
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
            val state = PsiDomainContextQuery.stateAt(identifier)
            val issues = domainModelOf(myFixture.file).fileScope.issues

            assertEquals(DomainKind.CONFIGURATION, state.domain)
            assertEquals(DomainRoot.Global, state.root)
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

        val state = PsiDomainContextQuery.stateAt(identifier)
        val issues = domainModelOf(myFixture.file).fileScope.issues

        assertEquals(DomainKind.DESCRIPTION, state.domain)
        assertTrue(state.root is DomainRoot.Namespace)
        assertNoIssue(PsiDomainContextQuery.stateAt(namespaceEnd).issues, "Unmatched")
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

        val state = PsiDomainContextQuery.stateAt(identifier)

        assertEquals(DomainKind.DESCRIPTION, state.domain)
        assertTrue(state.root is DomainRoot.Namespace)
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

        val demoRegion = requireNotNull(PsiDomainContextQuery.enclosingConfigurationRegion(identifiers.first()))
        val otherRegion = requireNotNull(PsiDomainContextQuery.enclosingConfigurationRegion(identifiers.last()))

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

    private fun domainModelOf(file: PsiFile): PsiDomainFileModel =
        PsiDomainModelCache.read { PsiDomainModelCache.modelInternal(file) }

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
        assertEquals(expected, PsiDomainContextQuery.stateAt(element).domain)
    }
}
