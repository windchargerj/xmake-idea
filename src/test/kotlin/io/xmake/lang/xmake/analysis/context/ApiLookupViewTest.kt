package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.lookup.DomainRoot

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import junit.framework.TestCase

class ApiLookupViewTest : TestCase() {

    fun testWithDomainPreservesRoot() {
        val context = ApiLookupView.configuration(
            ConfigurationDomainType.TARGET,
            DomainRoot.Namespace(name = "demo")
        )

        val scriptContext = context.withDomain(DomainKind.SCRIPT)

        assertEquals(DomainKind.SCRIPT, scriptContext.domain)
        assertEquals(context.root, scriptContext.root)
        assertTrue(scriptContext.callingScopes.isEmpty())
        assertEquals(listOf(scriptContext), scriptContext.scopes())
    }

    fun testLookupContextForStructuralEntryUsesParentRegion() {
        val regions = listOf(
            region("description", 0, 100, DomainKind.DESCRIPTION, DomainRoot.Global),
            region(
                id = "target",
                start = 10,
                end = 50,
                domain = DomainKind.CONFIGURATION,
                root = DomainRoot.Global,
                configurationType = ConfigurationDomainType.TARGET
            )
        )

        val view = LookupContext.forStructuralEntry(
            entryName = "target",
            statementStart = 10,
            identifierOffset = 12,
            regions = regions,
        )

        assertEquals(DomainKind.DESCRIPTION, view?.domain)
        assertEquals(DomainRoot.Global, view?.root)
        assertNull(view?.configurationType)
    }

    /** The file ends where its last region does, and an identifier at that offset is still
     *  inside a region that ends there. */
    fun testLookupContextForStructuralEntryKeepsARegionOpenUpToTheEndOfItsRegions() {
        val regions = listOf(
            region("description", 0, 100, DomainKind.DESCRIPTION, DomainRoot.Global),
            region(
                id = "target",
                start = 10,
                end = 100,
                domain = DomainKind.CONFIGURATION,
                root = DomainRoot.Global,
                configurationType = ConfigurationDomainType.TARGET
            )
        )

        val view = LookupContext.forStructuralEntry(
            entryName = "target",
            statementStart = 10,
            identifierOffset = 100,
            regions = regions,
        )

        assertEquals(DomainKind.DESCRIPTION, view?.domain)
    }

    fun testLookupContextForNestedStructuralEntryUsesContainingConfigurationRegion() {
        val regions = listOf(
            region("description", 0, 100, DomainKind.DESCRIPTION, DomainRoot.Global),
            region(
                id = "target",
                start = 10,
                end = 80,
                domain = DomainKind.CONFIGURATION,
                root = DomainRoot.Global,
                configurationType = ConfigurationDomainType.TARGET
            ),
            region(
                id = "option",
                start = 20,
                end = 40,
                domain = DomainKind.CONFIGURATION,
                root = DomainRoot.Global,
                configurationType = ConfigurationDomainType.OPTION
            )
        )

        val view = LookupContext.forStructuralEntry(
            entryName = "option",
            statementStart = 20,
            identifierOffset = 22,
            regions = regions,
        )

        assertEquals(DomainKind.CONFIGURATION, view?.domain)
        assertEquals(ConfigurationDomainType.TARGET, view?.configurationType)
    }

    fun testLookupContextForNonStructuralEntryReturnsNull() {
        val regions = listOf(region("description", 0, 100, DomainKind.DESCRIPTION, DomainRoot.Global))

        val view = LookupContext.forStructuralEntry(
            entryName = "set_project",
            statementStart = 10,
            identifierOffset = 12,
            regions = regions,
        )

        assertNull(view)
    }

    private fun region(
        id: String,
        start: Int,
        end: Int,
        domain: DomainKind,
        root: DomainRoot,
        configurationType: ConfigurationDomainType? = null
    ): DomainRegion =
        DomainRegion(
            id = id,
            location = SemanticLocation(fileIdentity, offset = start, rangeStartOffset = start, rangeEndOffset = end),
            domain = domain,
            configurationType = configurationType,
            root = root,
            evidenceSource = DomainEvidenceSource.PARSED
        )

    private companion object {
        val fileIdentity = FileIdentity("src/xmake.lua")
    }
}
