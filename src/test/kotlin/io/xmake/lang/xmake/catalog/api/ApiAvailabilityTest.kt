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

    fun testToStringNamesTheAvailableDomains() {
        assertEquals(
            "ApiAvailability(DESCRIPTION, CONFIGURATION)",
            ApiAvailability.DESCRIPTION_AND_CONFIGURATION.toString()
        )
        assertEquals("ApiAvailability(SCRIPT)", ApiAvailability.SCRIPT_ONLY.toString())
    }
}
