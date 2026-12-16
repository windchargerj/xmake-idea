package io.xmake.lang.xmake.catalog

import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import io.xmake.lang.xmake.catalog.policy.XMakeRuntimePolicyFacts
import junit.framework.TestCase

class CatalogSnapshotTest : TestCase() {

    fun testInitialUnavailableAndReadyEmptyAreDistinct() {
        val unavailable: CatalogSnapshot<XMakeApiCatalog> = CatalogSnapshot.Unavailable()
        val emptyCatalog = XMakeApiCatalog.from(XMakeRuntimeApiFacts())
        val ready = CatalogSnapshotTransitions.ready(unavailable, emptyCatalog)

        assertTrue(unavailable is CatalogSnapshot.Unavailable)
        assertEquals(CatalogRevision.INITIAL, unavailable.revision)
        assertEquals(CatalogRevision(1), ready.revision)
        assertEquals(emptyCatalog, ready.value)
    }

    fun testEquivalentSuccessKeepsRevisionAndValue() {
        val initial: CatalogSnapshot<XMakeApiCatalog> = CatalogSnapshot.Unavailable()
        val firstValue = apiCatalog("b", "a", "b")
        val equivalentValue = apiCatalog("a", "b")
        val first = CatalogSnapshotTransitions.ready(initial, firstValue)
        val refreshed = CatalogSnapshotTransitions.ready(first, equivalentValue)

        assertSame(first, refreshed)
        assertEquals(first.revision, refreshed.revision)
        assertEquals(equivalentValue, refreshed.value)
    }

    fun testChangedSuccessAdvancesRevision() {
        val initial: CatalogSnapshot<XMakeApiCatalog> = CatalogSnapshot.Unavailable()
        val first = CatalogSnapshotTransitions.ready(initial, apiCatalog("first"))
        val changed = CatalogSnapshotTransitions.ready(first, apiCatalog("second"))

        assertEquals(CatalogRevision(1), first.revision)
        assertEquals(CatalogRevision(2), changed.revision)
    }

    fun testApiAndPolicySnapshotsAdvanceIndependently() {
        val initialApi: CatalogSnapshot<XMakeApiCatalog> = CatalogSnapshot.Unavailable()
        val initialPolicy: CatalogSnapshot<XMakePolicyCatalog> = CatalogSnapshot.Unavailable()
        val apiReady = CatalogSnapshotTransitions.ready(initialApi, apiCatalog("api"))

        assertEquals(CatalogRevision(1), apiReady.revision)
        assertEquals(CatalogRevision.INITIAL, initialPolicy.revision)
        val emptyPolicy = XMakePolicyCatalog.from(XMakeRuntimePolicyFacts())
        val policyReady = CatalogSnapshotTransitions.ready(initialPolicy, emptyPolicy)
        assertTrue(policyReady.value.definitions.isEmpty())
        assertEquals(CatalogRevision(1), policyReady.revision)

        val changedApi = CatalogSnapshotTransitions.ready(apiReady, apiCatalog("changed"))
        assertEquals(CatalogRevision(2), changedApi.revision)
        assertSame(policyReady, CatalogSnapshotTransitions.ready(policyReady, emptyPolicy))
    }

    fun testRevisionRejectsNegativeAndOverflow() {
        assertFails { CatalogRevision(-1) }
        try {
            CatalogRevision(Long.MAX_VALUE).next()
            fail("Expected revision overflow")
        } catch (_: IllegalStateException) {
            // Expected local representation limit.
        }
    }

    private fun apiCatalog(vararg names: String): XMakeApiCatalog =
        XMakeApiCatalog.from(
            XMakeRuntimeApiFacts(
                descriptionBuiltinApis = names.map(::XMakeApiName),
            ),
        )


    private fun assertFails(action: () -> Unit) {
        try {
            action()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // Expected local invariant failure.
        }
    }
}
