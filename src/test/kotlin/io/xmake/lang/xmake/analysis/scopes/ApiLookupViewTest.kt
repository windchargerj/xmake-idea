package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.ide.completion.candidates.XMakeApiCompletionSource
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
}
