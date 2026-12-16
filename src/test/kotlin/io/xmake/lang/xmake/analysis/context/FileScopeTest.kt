package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.analysis.lookup.ExecutionScope

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import io.xmake.lang.xmake.language.source.TextSpan
import junit.framework.TestCase

class FileScopeTest : TestCase() {

    fun testRegionsAtOrdersMostSpecificRegionsFirst() {
        val scope = FileScope(
            fileIdentity = fileIdentity,
            regions = listOf(
                region("description", 0, 100, DomainKind.DESCRIPTION, DomainRoot.Global),
                region(
                    id = "target",
                    start = 10,
                    end = 50,
                    domain = DomainKind.CONFIGURATION,
                    root = DomainRoot.Namespace("target"),
                    configurationScopeKind = ConfigurationScopeKind.TARGET
                ),
                region("script", 20, 30, DomainKind.SCRIPT, DomainRoot.Global)
            )
        )

        assertEquals(
            listOf("script", "target", "description"),
            scope.regionsAt(25).map { it.id }
        )
        assertEquals("target", scope.enclosingRegion(25) { it.domain == DomainKind.CONFIGURATION }?.id)
    }

    fun testEndOffsetBelongsOnlyToFileEndingRegion() {
        val scope = FileScope(
            fileIdentity = fileIdentity,
            regions = listOf(
                region("description", 0, 100, DomainKind.DESCRIPTION, DomainRoot.Global),
                region("script", 20, 50, DomainKind.SCRIPT, DomainRoot.Global)
            )
        )

        assertEquals(listOf("description"), scope.regionsAt(100).map { it.id })
        assertEquals(listOf("description"), scope.regionsAt(50).map { it.id })
    }

    fun testStateAtUsesUnknownDescriptionFallbackOutsideKnownRegions() {
        val scope = FileScope(fileIdentity = fileIdentity, regions = emptyList())

        val state = scope.stateAt(12)

        assertEquals(DomainKind.DESCRIPTION, state.domain)
        assertEquals(DomainRoot.Unknown, state.root)
        assertEquals(DomainEvidenceSource.PARSED, state.evidenceSource)
        assertEquals("src/xmake.lua:12:12", state.region.id)
        assertEquals(12, state.location.offset)
        assertEquals(12, state.location.rangeStartOffset)
        assertEquals(12, state.location.rangeEndOffset)
    }

    fun testIssuesAtIncludesZeroLengthIssuesOnlyAtExactOffset() {
        val issue = DescriptionScopeIssue(
            severity = DescriptionScopeIssue.Severity.WARNING,
            message = "empty range",
            location = SemanticLocation(fileIdentity, offset = 42, rangeStartOffset = 42, rangeEndOffset = 42)
        )
        val scope = FileScope(fileIdentity = fileIdentity, regions = emptyList(), issues = listOf(issue))

        assertEquals(listOf(issue), scope.issuesAt(42))
        assertTrue(scope.issuesAt(41).isEmpty())
        assertTrue(scope.issuesAt(43).isEmpty())
    }

    fun testScriptSearchRootRangeAtChoosesSmallestContainingRange() {
        val scope = FileScope(
            fileIdentity = fileIdentity,
            regions = listOf(region("description", 0, 100, DomainKind.DESCRIPTION, DomainRoot.Global)),
            scriptSearchRootRanges = listOf(
                TextSpan(0, 100),
                TextSpan(20, 60),
                TextSpan(30, 60)
            )
        )

        assertEquals(TextSpan(30, 60), scope.scriptSearchRootRangeAt(45))
        assertEquals(TextSpan(0, 100), scope.scriptSearchRootRangeAt(100))
    }

    private fun region(
        id: String,
        start: Int,
        end: Int,
        domain: DomainKind,
        root: DomainRoot,
        configurationScopeKind: ConfigurationScopeKind? = null
    ): DomainRegion =
        DomainRegion(
            id = id,
            location = SemanticLocation(fileIdentity, offset = start, rangeStartOffset = start, rangeEndOffset = end),
            lookupView = when (domain) {
                DomainKind.DESCRIPTION -> ApiLookupView.Direct(ExecutionScope.Description(root))
                DomainKind.CONFIGURATION -> ApiLookupView.configuration(requireNotNull(configurationScopeKind), root)
                DomainKind.SCRIPT -> ApiLookupView.Direct(ExecutionScope.Script(root))
                DomainKind.UNKNOWN -> ApiLookupView.Direct(ExecutionScope.Unknown)
            },
            evidenceSource = DomainEvidenceSource.PARSED
        )

    private companion object {
        val fileIdentity = FileIdentity("src/xmake.lua")
    }
}
