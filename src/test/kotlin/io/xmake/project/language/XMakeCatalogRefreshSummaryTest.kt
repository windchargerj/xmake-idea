package io.xmake.project.language

import junit.framework.TestCase

class XMakeCatalogRefreshSummaryTest : TestCase() {

    fun testPartialSuccessReportsBothDescriptionAndDumpErrorsForTheSelectedRuntime() {
        val answer = XMakeApis(
            xmakeVersion = "xmake v3.1.2",
            projectDescriptionLoaded = false,
            errors = listOf("policies: unavailable", "toolchains: unavailable"),
        )
        val state = XMakeCatalogRefreshState(
            generation = 1,
            latestAttempt = XMakeCatalogLatestAttempt.Success,
            lastSuccess = XMakeCatalogRefreshSuccess(answer, generation = 1),
        )
        assertEquals(
            "Last refresh: OK, xmake v3.1.2; the project's description did not load, so the scope kinds are xmake's own; " +
                "the xmake in use answered incompletely: policies: unavailable; toolchains: unavailable.",
            state.settingsSummary(servesAnAnswer = true),
        )
        assertEquals("Waiting for the selected xmake to answer.", state.settingsSummary(servesAnAnswer = false))
    }

    fun testFailedRefreshOnlyMentionsFallbackWhenThePreviousCatalogCanBeUsed() {
        val state = XMakeCatalogRefreshState(
            generation = 2,
            latestAttempt = XMakeCatalogLatestAttempt.Failure(XMakeCatalogRefreshFailureKind.SCHEMA),
            lastSuccess = XMakeCatalogRefreshSuccess(XMakeApis(), generation = 1),
        )
        assertEquals(
            "Last refresh failed (the answer of xmake could not be read); the previous answer is still in use.",
            state.settingsSummary(servesAnAnswer = true),
        )
        assertEquals(
            "Last refresh failed (the answer of xmake could not be read); no API catalog until a refresh succeeds.",
            state.settingsSummary(servesAnAnswer = false),
        )
    }
}
