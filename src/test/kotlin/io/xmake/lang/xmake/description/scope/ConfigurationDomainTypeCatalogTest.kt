package io.xmake.lang.xmake.description.scope

import io.xmake.project.language.XMakeApis
import junit.framework.TestCase
import kotlinx.serialization.json.Json

/** The configuration scopes against the API registrations xmake itself reports. */
class ConfigurationDomainTypeCatalogTest : TestCase() {

    /** xmake registers a scope kind by the first API defined for it (`interpreter:api_define`), so
     *  the scopes its registered APIs name are the configuration scopes there are, and the rules
     *  know exactly those. */
    fun testConfigurationScopesAreTheScopesXmakeRegistersApisFor() {
        val fixture = requireNotNull(javaClass.getResource("/testData/xmake_apis_v3_1_2.json")) {
            "the xmake v3.1.2 API fixture is missing"
        }.readText()
        val registrations = Json { ignoreUnknownKeys = true }.decodeFromString<XMakeApis>(fixture).runtimeApiRegistrations
        val registeredScopes = registrations
            .mapNotNull { registration -> registration.name.takeIf { '.' in it }?.substringBefore('.') }
            .toSet()

        assertEquals(
            ConfigurationDomainType.builtins.mapTo(linkedSetOf()) { it.toDescriptionKeyword() },
            registeredScopes,
        )
    }
}
