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
        val description = region(0, 100, ExecutionScope.Description())
        val target = region(
            10, 50, ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET), DomainRoot.Namespace("target"))
        )
        val script = region(20, 30, ExecutionScope.Script())
        val scope = FileScope(fileIdentity, listOf(description, target, script))

        assertEquals(listOf(script, target, description), scope.regionsAt(25))
        assertEquals(target, scope.enclosingConfigurationRegion(25))
    }

    fun testEqualRangesUseTheSamePriorityForRegionAndStateAtEof() {
        val description = region(0, 50, ExecutionScope.Description())
        val namespace = region(0, 50, ExecutionScope.Description(DomainRoot.Namespace("demo")))
        val target = region(0, 50, ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET)))
        val hook = region(0, 50, ExecutionScope.Script())
        val scope = FileScope(fileIdentity, listOf(description, namespace, target, hook))

        assertEquals(listOf(hook, target, namespace, description), scope.regionsAt(50))
        val state = scope.stateAt(50)
        assertEquals(hook, scope.regionAt(50))
        assertEquals(hook, state.region)
        assertEquals(DomainKind.SCRIPT, state.primaryScope.domain)
        assertEquals(50, state.location.offset)
    }

    fun testEndOffsetBelongsOnlyToFileEndingRegion() {
        val description = region(0, 100, ExecutionScope.Description())
        val script = region(20, 50, ExecutionScope.Script())
        val scope = FileScope(fileIdentity, listOf(description, script))

        assertEquals(listOf(description), scope.regionsAt(100))
        assertEquals(listOf(description), scope.regionsAt(50))
    }

    fun testStateAtUsesUnknownDescriptionFallbackOutsideKnownRegions() {
        val scope = FileScope(fileIdentity = fileIdentity, regions = emptyList())

        val state = scope.stateAt(12)

        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertEquals(DomainRoot.Unknown, state.primaryScope.root)
        assertEquals(DomainEvidenceSource.PARSED, state.region.evidenceSource)
        assertEquals(fileIdentity, state.location.fileIdentity)
        assertEquals(state.region, scope.regionAt(12))
        assertEquals(13, scope.stateAt(13).location.offset)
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
            regions = listOf(region(0, 100, ExecutionScope.Description())),
            scriptSearchRootRanges = listOf(
                TextSpan(0, 100),
                TextSpan(20, 60),
                TextSpan(30, 60)
            )
        )

        assertEquals(TextSpan(30, 60), scope.scriptSearchRootRangeAt(45))
        assertEquals(TextSpan(0, 100), scope.scriptSearchRootRangeAt(100))
    }

    private fun region(start: Int, end: Int, scope: ExecutionScope): DomainRegion =
        DomainRegion(
            location = SemanticLocation(fileIdentity, offset = start, rangeStartOffset = start, rangeEndOffset = end),
            lookupView = ApiLookupView.Direct(scope),
            evidenceSource = DomainEvidenceSource.PARSED
        )

    private companion object {
        val fileIdentity = FileIdentity("src/xmake.lua")
    }
}
