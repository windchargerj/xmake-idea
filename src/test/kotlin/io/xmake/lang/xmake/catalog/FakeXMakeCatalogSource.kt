package io.xmake.lang.xmake.catalog

import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog

class FakeXMakeCatalogSource(
    allowHostFallback: Boolean = false,
    localProjectDirectory: String? = null,
) : XMakeCatalogSource {
    @Volatile
    private var current = ProjectApiSnapshot(CatalogSnapshot.Unavailable(), allowHostFallback, localProjectDirectory)
    private var policySnapshot: CatalogSnapshot<XMakePolicyCatalog> = CatalogSnapshot.Unavailable()
    private val listeners = XMakeCatalogListeners()

    var allowHostFallback: Boolean
        get() = current.allowHostFallback
        set(value) { current = current.copy(allowHostFallback = value) }

    var localProjectDirectory: String?
        get() = current.localProjectDirectory
        set(value) { current = current.copy(localProjectDirectory = value) }

    override fun apiSnapshot(): ProjectApiSnapshot = current

    override fun policyCatalog(): CatalogSnapshot<XMakePolicyCatalog> = policySnapshot

    override fun addCatalogListener(listener: XMakeCatalogListener) = listeners.add(listener)

    override fun removeCatalogListener(listener: XMakeCatalogListener) = listeners.remove(listener)

    fun publishApi(value: XMakeApiCatalog) {
        val next = CatalogSnapshotTransitions.ready(current.catalog, value)
        if (next === current.catalog) return
        current = current.copy(catalog = next)
        listeners.tell()
    }

    fun clearApi() {
        current = current.copy(catalog = CatalogSnapshot.Unavailable())
        listeners.tell()
    }

    fun publishPolicy(value: XMakePolicyCatalog) {
        policySnapshot = CatalogSnapshotTransitions.ready(policySnapshot, value)
    }
}
