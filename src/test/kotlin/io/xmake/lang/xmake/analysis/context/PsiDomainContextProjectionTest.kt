package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.imports.lookup.PsiImportScanRootQuery
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue

class PsiDomainContextProjectionTest : XMakeTestCase() {

    fun testDescriptionStateProjectsParsedGlobalDomain() {
        val identifier = identifierAtCaret(
            """
            add_de<caret>fines("GLOBAL")
            """.trimIndent()
        )

        val state = PsiDomainContextQuery.stateAt(identifier)

        assertEquals(DomainKind.DESCRIPTION, state.domain)
        assertEquals(DomainRoot.Global, state.root)
        assertEquals(DomainEvidenceSource.PARSED, state.evidenceSource)
        assertValidLocation(state)
    }

    fun testConfigurationStateProjectsTargetType() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                set_ki<caret>nd("binary")
            target_end()
            """.trimIndent()
        )

        val state = PsiDomainContextQuery.stateAt(identifier)

        assertEquals(DomainKind.CONFIGURATION, state.domain)
        assertEquals(ConfigurationDomainType.TARGET, state.configurationType)
    }

    fun testConfigurationProjectionMapsTypesByNameNotOrdinal() {
        assertConfigurationType(
            ConfigurationDomainType.RULE,
            """
            rule("generated")
                add_de<caret>ps("base")
            rule_end()
            """.trimIndent()
        )
        assertConfigurationType(
            ConfigurationDomainType.PACKAGE,
            """
            package("zlib")
                set_home<caret>page("https://zlib.net")
            package_end()
            """.trimIndent()
        )
        assertConfigurationType(
            ConfigurationDomainType.TOOLCHAIN,
            """
            toolchain("clang")
                set_ki<caret>nd("standalone")
            toolchain_end()
            """.trimIndent()
        )
    }

    fun testScriptStateInsideHookProjectsScriptDomain() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    im<caret>port("core.base.json")
                end)
            target_end()
            """.trimIndent()
        )

        val state = PsiDomainContextQuery.stateAt(identifier)

        assertEquals(DomainKind.SCRIPT, state.domain)
    }

    fun testRecoveryRegionProjectsRecoveredEvidenceSource() {
        identifierAtCaret(
            """
            target("")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )
        val targetEnd = findTargetEndIdentifier()

        val state = PsiDomainContextQuery.stateAt(targetEnd)

        assertEquals(DomainKind.CONFIGURATION, state.domain)
        assertEquals(DomainEvidenceSource.RECOVERED, state.evidenceSource)
        assertEquals(DomainEvidenceSource.RECOVERED, state.region?.evidenceSource)
    }

    fun testCaseVariantEntryOpensNoConfigurationRegion() {
        configureXMakeLua(
            """
            TARGET("x")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        assertTrue(
            "expected no configuration region, got " +
                PsiDomainContextQuery.regions(myFixture.file)
                    .filter { it.domain == DomainKind.CONFIGURATION },
            PsiDomainContextQuery.regions(myFixture.file).none { it.domain == DomainKind.CONFIGURATION },
        )
    }

    fun testRuntimeRegisteredScopeKindOpensAndClosesItsRegion() {
        publishXMakeApis(recordedApis { it.copy(projectScopeKinds = it.projectScopeKinds + "xpack") })
        configureXMakeLua(
            """
            xpack("a")
                set_kind("binary")
            xpack_end()
            """.trimIndent()
        )

        val region = PsiDomainContextQuery.regions(myFixture.file).single {
            it.domain == DomainKind.CONFIGURATION
        }

        assertEquals(ConfigurationDomainType.Custom("xpack"), region.configurationType)
        assertEquals(0, region.rangeStartOffset)
        val closingCallEnd = myFixture.file.text.indexOf("xpack_end()") + "xpack_end()".length
        assertEquals(closingCallEnd, region.rangeEndOffset)
    }

    fun testDomainRegionProjectsDomainRootAndConfigurationType() {
        identifierAtCaret(
            """
            namespace("ns")
                target("demo")
                    add_de<caret>fines("NS_ROOT")
                target_end()
            namespace_end()
            """.trimIndent()
        )

        val regions = PsiDomainContextQuery.regions(myFixture.file)
        val namespaceRegion = regions.single {
            it.domain == DomainKind.DESCRIPTION && it.root is DomainRoot.Namespace
        }
        val targetRegion = regions.single {
            it.domain == DomainKind.CONFIGURATION && it.configurationType == ConfigurationDomainType.TARGET
        }

        assertEquals(DomainEvidenceSource.PARSED, namespaceRegion.evidenceSource)
        assertEquals("ns", (namespaceRegion.root as DomainRoot.Namespace).name)
        assertEquals(namespaceRegion.root, targetRegion.root)
        assertNotNull(targetRegion.rangeStartOffset)
        assertNotNull(targetRegion.rangeEndOffset)
    }

    fun testScopeIssueProjectsErrorWithMessageAndLocation() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                optio<caret>n_end()
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val state = PsiDomainContextQuery.stateAt(identifier)
        val issue = state.issues.single()

        assertEquals(DescriptionScopeIssue.Severity.ERROR, issue.severity)
        assertTrue(issue.message.isNotBlank())
        assertNotNull(issue.location)
        assertTrue(requireNotNull(issue.location).fileIdentity.value.isNotBlank())
    }

    fun testNamedNestedNamespaceProjectsParentChain() {
        val identifier = identifierAtCaret(
            """
            namespace("outer")
                namespace("inner")
                    add_de<caret>fines("NS_ROOT")
                namespace_end()
            namespace_end()
            """.trimIndent()
        )

        val state = PsiDomainContextQuery.stateAt(identifier)
        val innerRoot = state.root as? DomainRoot.Namespace ?: error("Expected inner namespace root")
        val outerRoot = innerRoot.parent as? DomainRoot.Namespace ?: error("Expected outer namespace root")

        assertEquals("inner", innerRoot.name)
        assertEquals("outer", outerRoot.name)
        assertEquals(DomainRoot.Global, outerRoot.parent)
    }

    fun testDynamicNamespaceNameProjectsAnonymousRootIdentity() {
        val identifier = identifierAtCaret(
            """
            local ns = "dynamic"
            namespace(ns)
                add_de<caret>fines("NS_ROOT")
            namespace_end()
            """.trimIndent()
        )

        val state = PsiDomainContextQuery.stateAt(identifier)
        val namespaceRoot = state.root as? DomainRoot.Namespace ?: error("Expected anonymous namespace root")

        assertNull(namespaceRoot.name)
        assertTrue(namespaceRoot.identity.isNotBlank())
        assertEquals(listOf(namespaceRoot.identity), namespaceRoot.identityPath)
    }

    fun testDynamicNamespaceRegionProjectsAnonymousRootIdentity() {
        identifierAtCaret(
            """
            local ns = "dynamic"
            namespace(ns)
                add_de<caret>fines("NS_ROOT")
            namespace_end()
            """.trimIndent()
        )

        val namespaceRoot = PsiDomainContextQuery.regions(myFixture.file)
            .map { it.root }
            .filterIsInstance<DomainRoot.Namespace>()
            .single()

        assertNull(namespaceRoot.name)
        assertTrue(namespaceRoot.identity.isNotBlank())
        assertEquals(listOf(namespaceRoot.identity), namespaceRoot.identityPath)
    }

    fun testScriptSearchRootProjectsCurrentHookBlockRange() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                end)
                on_config(function (target)
                    opt<caret>ion.showmenu()
                end)
            target_end()
            """.trimIndent()
        )

        val root = PsiImportScanRootQuery.rootAt(identifier)
        val rootText = myFixture.file.text.substring(
            requireNotNull(root.rangeStartOffset),
            requireNotNull(root.rangeEndOffset)
        )

        assertFalse(root.isFileRoot)
        assertTrue(requireNotNull(root.location.rangeSpan).contains(identifier.textOffset))
        assertTrue(rootText.contains("option.showmenu"))
        assertFalse(rootText.contains("import(\"core.base.json\")"))
    }

    fun testScriptSearchRootsProjectFileAndScriptRanges() {
        identifierAtCaret(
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

        val roots = PsiImportScanRootQuery.scanEntries(myFixture.file).map { it.root }

        assertEquals(1, roots.count { it.isFileRoot })
        assertTrue(roots.any { !it.isFileRoot })
        assertTrue(roots.all { it.id.isNotBlank() })
        assertTrue(roots.all { it.location.fileIdentity.value.isNotBlank() })
    }

    private fun assertConfigurationType(expectedType: ConfigurationDomainType, code: String) {
        val identifier = identifierAtCaret(code)
        val state = PsiDomainContextQuery.stateAt(identifier)

        assertEquals(DomainKind.CONFIGURATION, state.domain)
        assertEquals(expectedType, state.configurationType)
    }

    private fun assertValidLocation(state: DomainState) {
        val location = state.location
        val rangeStartOffset = requireNotNull(location.rangeStartOffset)
        val rangeEndOffset = requireNotNull(location.rangeEndOffset)
        assertTrue(location.fileIdentity.value.isNotBlank())
        assertTrue(location.offset >= 0)
        assertTrue(rangeStartOffset >= 0)
        assertTrue(rangeEndOffset >= rangeStartOffset)
        assertTrue(location.offset in rangeStartOffset..rangeEndOffset)
    }

    private fun findTargetEndIdentifier(): LuaIdentifier =
        PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .first { it.text == "target_end" }
}
