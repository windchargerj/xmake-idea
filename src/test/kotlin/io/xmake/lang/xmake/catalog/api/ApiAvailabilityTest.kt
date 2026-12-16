package io.xmake.lang.xmake.catalog.api

import junit.framework.TestCase

class ApiAvailabilityTest : TestCase() {

    fun testEachValueAnswersInItsDomainsAlone() {
        val descriptionAndConfiguration = ApiAvailability.DESCRIPTION_AND_CONFIGURATION

        assertTrue(descriptionAndConfiguration.isAvailableIn(DomainKind.DESCRIPTION))
        assertTrue(descriptionAndConfiguration.isAvailableIn(DomainKind.CONFIGURATION))
        assertFalse(descriptionAndConfiguration.isAvailableIn(DomainKind.SCRIPT))
        assertTrue(descriptionAndConfiguration.isDescriptionAvailable)
        assertTrue(descriptionAndConfiguration.isConfigurationAvailable)
        assertFalse(descriptionAndConfiguration.isScriptAvailable)

        val scriptOnly = ApiAvailability.SCRIPT_ONLY

        assertTrue(scriptOnly.isAvailableIn(DomainKind.SCRIPT))
        assertFalse(scriptOnly.isAvailableIn(DomainKind.DESCRIPTION))
        assertFalse(scriptOnly.isAvailableIn(DomainKind.CONFIGURATION))
        assertTrue(scriptOnly.isScriptAvailable)
        assertFalse(scriptOnly.isDescriptionAvailable)
    }

    fun testNoValueAnswersInTheUnknownDomain() {
        listOf(
            ApiAvailability.DESCRIPTION_ONLY,
            ApiAvailability.CONFIGURATION_ONLY,
            ApiAvailability.SCRIPT_ONLY,
            ApiAvailability.DESCRIPTION_AND_CONFIGURATION,
        ).forEach { availability ->
            assertFalse(availability.isAvailableIn(DomainKind.UNKNOWN))
        }
    }

    fun testDiagnosticsNameEachAvailableDomainOnceAndOmitUnavailableDomains() {
        fun assertDomains(availability: ApiAvailability, vararg expected: DomainKind) {
            val message = availability.toString()
            val words = message.split(Regex("""\W+"""))
            for (domain in DomainKind.entries) {
                val count = words.count { it.equals(domain.name, ignoreCase = true) }
                assertEquals("$domain in $message", if (domain in expected) 1 else 0, count)
            }
        }

        assertDomains(ApiAvailability.DESCRIPTION_ONLY, DomainKind.DESCRIPTION)
        assertDomains(ApiAvailability.CONFIGURATION_ONLY, DomainKind.CONFIGURATION)
        assertDomains(ApiAvailability.SCRIPT_ONLY, DomainKind.SCRIPT)
        assertDomains(
            ApiAvailability.DESCRIPTION_AND_CONFIGURATION,
            DomainKind.DESCRIPTION,
            DomainKind.CONFIGURATION,
        )
    }
}
