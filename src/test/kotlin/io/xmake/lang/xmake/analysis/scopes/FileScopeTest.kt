package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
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
        assertEquals("target", scope.enclosingConfigurationRegion(25)?.id)
    }

    fun testEqualRangesUseTheSamePriorityForRegionAndStateAtEof() {
        val regions = listOf(
            region("description", 0, 50, DomainKind.DESCRIPTION, DomainRoot.Global),
            region("namespace", 0, 50, DomainKind.DESCRIPTION, DomainRoot.Namespace("demo")),
            region("target", 0, 50, DomainKind.CONFIGURATION, DomainRoot.Global, ConfigurationScopeKind.TARGET),
            region("hook", 0, 50, DomainKind.SCRIPT, DomainRoot.Global)
        )
        val scope = FileScope(fileIdentity, regions)
        assertEquals(listOf("hook", "target", "namespace", "description"), scope.regionsAt(50).map { it.id })
        val state = scope.stateAt(50)
        assertEquals("hook", scope.regionAt(50).id)
        assertEquals("hook", state.region.id)
        assertEquals(DomainKind.SCRIPT, state.primaryScope.domain)
        assertEquals(50, state.location.offset)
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

        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertEquals(DomainRoot.Unknown, state.primaryScope.root)
        assertEquals(DomainEvidenceSource.PARSED, state.region.evidenceSource)
        assertEquals(fileIdentity, state.location.fileIdentity)
        assertTrue(state.region.id.isNotBlank())
        assertEquals(state.region.id, scope.regionAt(12).id)
        assertFalse(state.region.id == scope.regionAt(13).id)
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
