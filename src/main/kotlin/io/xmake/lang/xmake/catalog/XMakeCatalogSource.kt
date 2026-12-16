package io.xmake.lang.xmake.catalog

import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import java.util.concurrent.CopyOnWriteArrayList

/** API and policy snapshots from the selected Xmake runtime. */
interface XMakeCatalogSource {
    fun apiCatalog(): CatalogSnapshot<XMakeApiCatalog>

    fun policyCatalog(): CatalogSnapshot<XMakePolicyCatalog>

    /** Listeners run on the publishing thread after the new snapshot is visible. They must not throw. */
    fun addCatalogListener(listener: XMakeCatalogListener)

    fun removeCatalogListener(listener: XMakeCatalogListener)

    /** Refreshes both catalogs, coalescing pending requests. */
    fun requestRefresh() {}

    /** Settings summary of the latest refresh, including any failure and fallback data. */
    fun lastRefreshResult(): String = ""

    /** Show the editor banner when the last refresh found no build profile with Xmake configured. */
    fun editorsShowNoXmake(): Boolean = false
}

/** Sorted, distinct policy names. An unavailable catalog returns null, an empty one returns an empty list. */
internal fun XMakeCatalogSource.knownPolicyNames(): List<String>? =
    when (val snapshot = policyCatalog()) {
        is CatalogSnapshot.Unavailable -> null
        is CatalogSnapshot.Ready -> snapshot.value.definitions
            .asSequence()
            .map { definition -> definition.name.value }
            .filter(String::isNotBlank)
            .distinct()
            .sorted()
            .toList()
    }

/** Catalog changes can invalidate editor results even when the file and caret stay unchanged. */
fun interface XMakeCatalogListener {
    fun catalogChanged()
}

class XMakeCatalogListeners {
    private val listeners = CopyOnWriteArrayList<XMakeCatalogListener>()

    fun add(listener: XMakeCatalogListener) {
        listeners += listener
    }

    fun remove(listener: XMakeCatalogListener) {
        listeners -= listener
    }

    fun tell() {
        listeners.forEach { it.catalogChanged() }
    }
}
