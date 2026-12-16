package io.xmake.lang.xmake.catalog

import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog

class FakeXMakeCatalogSource(
    override var allowHostFallback: Boolean = true,
    override var localProjectDirectory: String? = null,
) : XMakeCatalogSource {
    private var apiSnapshot: CatalogSnapshot<XMakeApiCatalog> = CatalogSnapshot.Unavailable()
    private var policySnapshot: CatalogSnapshot<XMakePolicyCatalog> = CatalogSnapshot.Unavailable()
    private val listeners = XMakeCatalogListeners()

    override fun apiCatalog(): CatalogSnapshot<XMakeApiCatalog> = apiSnapshot

    override fun policyCatalog(): CatalogSnapshot<XMakePolicyCatalog> = policySnapshot

    override fun addCatalogListener(listener: XMakeCatalogListener) = listeners.add(listener)

    override fun removeCatalogListener(listener: XMakeCatalogListener) = listeners.remove(listener)

    fun publishApi(value: XMakeApiCatalog) {
        val next = CatalogSnapshotTransitions.ready(apiSnapshot, value)
        val changed = next !== apiSnapshot
        apiSnapshot = next
        if (changed) listeners.tell()
    }

    fun clearApi() {
        apiSnapshot = CatalogSnapshot.Unavailable()
        listeners.tell()
    }

    fun publishPolicy(value: XMakePolicyCatalog) {
        policySnapshot = CatalogSnapshotTransitions.ready(policySnapshot, value)
    }
}
