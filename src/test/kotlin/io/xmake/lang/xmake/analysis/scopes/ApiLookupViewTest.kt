package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.ide.completion.candidates.XMakeApiCompletionSource
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import junit.framework.TestCase

class ApiLookupViewTest : TestCase() {

    fun testTargetAndOptionShareTheConfigurationDomainButHaveDistinctScopeKinds() {
        val target = ApiLookupView.configuration(scopeKind = ConfigurationScopeKind.TARGET).primary
        val option = ApiLookupView.configuration(scopeKind = ConfigurationScopeKind.OPTION).primary

        assertEquals(DomainKind.CONFIGURATION, target.domain)
        assertEquals(DomainKind.CONFIGURATION, option.domain)
        assertEquals(ConfigurationScopeKind.TARGET, target.configurationScopeKind)
        assertEquals(ConfigurationScopeKind.OPTION, option.configurationScopeKind)
    }

    fun testDescriptionRootUsesTargetApisWithoutEnteringAConfigurationScope() {
        val root = ApiLookupView.DESCRIPTION_GLOBAL_ROOT

        assertEquals(DomainKind.DESCRIPTION, root.primary.domain)
        assertNull(root.primary.configurationScopeKind)
        assertEquals(ConfigurationScopeKind.TARGET, root.commonDescriptionApiScopeKind)
    }

    fun testScriptCompletionPreservesRootWithoutInheritingOtherCallers() {
        val root = DomainRoot.Namespace("demo")
        val view = ApiLookupView.Callers(listOf(ExecutionScope.Script(root), ExecutionScope.Description()))
        val script = XMakeApiCompletionSource.instanceCompletionView(view)

        assertEquals(DomainKind.SCRIPT, script.primary.domain)
        assertEquals(root, script.primary.root)
        assertEquals(listOf(ExecutionScope.Script(root)), script.possibleScopes)
        assertFalse(script.includesEnvironmentBindings)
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
                configurationScopeKind = ConfigurationScopeKind.TARGET
            )
        )

        val view = LookupContext.forStructuralEntry(
            entryName = "target",
            statementStart = 10,
            identifierOffset = 12,
            scopes = FileScope(fileIdentity, regions),
        )

        assertEquals(DomainKind.DESCRIPTION, view?.primary?.domain)
        assertEquals(DomainRoot.Global, view?.primary?.root)
        assertNull(view?.primary?.configurationScopeKind)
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
                configurationScopeKind = ConfigurationScopeKind.TARGET
            )
        )

        val view = LookupContext.forStructuralEntry(
            entryName = "target",
            statementStart = 10,
            identifierOffset = 100,
            scopes = FileScope(fileIdentity, regions),
        )

        assertEquals(DomainKind.DESCRIPTION, view?.primary?.domain)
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
                configurationScopeKind = ConfigurationScopeKind.TARGET
            ),
            region(
                id = "option",
                start = 20,
                end = 40,
                domain = DomainKind.CONFIGURATION,
                root = DomainRoot.Global,
                configurationScopeKind = ConfigurationScopeKind.OPTION
            )
        )

        val view = LookupContext.forStructuralEntry(
            entryName = "option",
            statementStart = 20,
            identifierOffset = 22,
            scopes = FileScope(fileIdentity, regions),
        )

        assertEquals(DomainKind.CONFIGURATION, view?.primary?.domain)
        assertEquals(ConfigurationScopeKind.TARGET, view?.primary?.configurationScopeKind)
    }

    fun testLookupContextForNonStructuralEntryReturnsNull() {
        val regions = listOf(region("description", 0, 100, DomainKind.DESCRIPTION, DomainRoot.Global))

        val view = LookupContext.forStructuralEntry(
            entryName = "set_project",
            statementStart = 10,
            identifierOffset = 12,
            scopes = FileScope(fileIdentity, regions),
        )

        assertNull(view)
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
