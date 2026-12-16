package io.xmake.lang.xmake.catalog

import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import java.util.concurrent.CopyOnWriteArrayList

/** API and policy snapshots from the selected Xmake runtime. */
interface XMakeCatalogSource {
    /** Host discovery is only valid when no toolkit or remote environment supplies the runtime. */
    val allowHostFallback: Boolean get() = true

    /** The locally readable project directory, or null when no local path is known. */
    val localProjectDirectory: String? get() = null

    fun apiCatalog(): CatalogSnapshot<XMakeApiCatalog>

    fun policyCatalog(): CatalogSnapshot<XMakePolicyCatalog>

    /** Listeners run on the publishing thread after the new snapshot is visible. They must not throw. */
    fun addCatalogListener(listener: XMakeCatalogListener)

    fun removeCatalogListener(listener: XMakeCatalogListener)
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
