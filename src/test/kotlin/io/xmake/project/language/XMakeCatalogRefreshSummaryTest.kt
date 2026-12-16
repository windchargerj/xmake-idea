package io.xmake.project.language

import io.xmake.lang.xmake.catalog.api.XMakeRuntimeEnvironment
import junit.framework.TestCase

class XMakeCatalogRefreshSummaryTest : TestCase() {

    fun testPartialSuccessReportsBothDescriptionAndDumpErrorsForTheSelectedRuntime() {
        val environment = XMakeRuntimeEnvironment(
            xmakeVersion = "xmake v3.1.2",
            projectDescriptionLoaded = false,
        )
        val state = XMakeCatalogRefreshState.Success(
            generation = 1,
            errors = listOf("policies: unavailable", "toolchains: unavailable"),
        )
        assertEquals(
            "Last refresh: OK, xmake v3.1.2; the project's description did not load, so the scope kinds are xmake's own; " +
                "the xmake in use answered incompletely: policies: unavailable; toolchains: unavailable.",
            state.settingsSummary(environment),
        )
        assertEquals("Waiting for the selected xmake to answer.", state.onRuntimeChange().settingsSummary(null))
    }

    fun testFailedRefreshOnlyMentionsFallbackWhenThePreviousCatalogCanBeUsed() {
        val state = XMakeCatalogRefreshState.Failure(generation = 2, kind = XMakeCatalogRefreshFailureKind.SCHEMA)
        assertEquals(
            "Last refresh failed (the answer of xmake could not be read); the previous answer is still in use.",
            state.settingsSummary(XMakeRuntimeEnvironment()),
        )
        assertEquals(
            "Last refresh failed (the answer of xmake could not be read); no API catalog until a refresh succeeds.",
            state.settingsSummary(null),
        )
    }
}
