package io.xmake.lang.xmake.catalog

import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import io.xmake.lang.xmake.catalog.policy.XMakeRuntimePolicyFacts
import junit.framework.TestCase

class XMakeCatalogSourceTest : TestCase() {

    fun testFakeStartsWithIndependentUnavailableSnapshots() {
        val source: XMakeCatalogSource = FakeXMakeCatalogSource()

        assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)
        assertTrue(source.policyCatalog() is CatalogSnapshot.Unavailable)
        assertEquals(CatalogRevision.INITIAL, source.apiCatalog().revision)
        assertEquals(CatalogRevision.INITIAL, source.policyCatalog().revision)
    }

    fun testPublishingApiDoesNotChangePolicySlot() {
        val source = FakeXMakeCatalogSource()
        source.publishApi(apiCatalog("api"))

        assertTrue(source.apiCatalog() is CatalogSnapshot.Ready)
        assertEquals(CatalogRevision(1), source.apiCatalog().revision)
        assertTrue(source.policyCatalog() is CatalogSnapshot.Unavailable)
        assertEquals(CatalogRevision.INITIAL, source.policyCatalog().revision)
    }

    fun testPublishingPolicyDoesNotChangeApiSlot() {
        val source = FakeXMakeCatalogSource()
        source.publishPolicy(policyCatalog())

        assertTrue(source.apiCatalog() is CatalogSnapshot.Unavailable)
        assertTrue(source.policyCatalog() is CatalogSnapshot.Ready)
        assertEquals(CatalogRevision(1), source.policyCatalog().revision)
    }

    fun testEquivalentCatalogKeepsTheRevision() {
        val source = FakeXMakeCatalogSource()
        source.publishApi(apiCatalog("b", "a", "b"))
        source.publishApi(apiCatalog("a", "b"))

        assertEquals(CatalogRevision(1), source.apiCatalog().revision)
    }

    private fun apiCatalog(vararg names: String): XMakeApiCatalog =
        XMakeApiCatalog.from(
            XMakeRuntimeApiFacts(
                descriptionBuiltinApis = names.map(::XMakeApiName),
            ),
        )

    private fun policyCatalog(): XMakePolicyCatalog =
        XMakePolicyCatalog.from(XMakeRuntimePolicyFacts())

}
