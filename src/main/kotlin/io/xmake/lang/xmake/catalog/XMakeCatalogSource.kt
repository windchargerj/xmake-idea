package io.xmake.lang.xmake.catalog

import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import java.util.concurrent.CopyOnWriteArrayList

/** Port for the selected Xmake runtime's catalogs: the read-only snapshots the model and the
 *  editors read, and the refresh side the settings page and the banner talk to. */
interface XMakeCatalogSource {
    fun apiCatalog(): CatalogSnapshot<XMakeApiCatalog>

    fun policyCatalog(): CatalogSnapshot<XMakePolicyCatalog>

    /** Wants to be told when this source answered another catalog: on the thread that recorded
     *  the answer, once the answer is in place. A listener must not throw. */
    fun addCatalogListener(listener: XMakeCatalogListener)

    fun removeCatalogListener(listener: XMakeCatalogListener)

    /** Asks xmake again for both catalogs; conflated with the requests still waiting. */
    fun requestRefresh() {}

    /** What the settings page tells of the refreshes so far: the xmake that answered and, when
     *  it loaded no project description, that the scope kinds are its own; or why the last one
     *  failed and what the editors get instead of its answer. */
    fun lastRefreshResult(): String = ""

    /** Whether the latest refresh attempt failed because no build profile selects an xmake:
     *  an xmake.lua then carries the banner that says so. */
    fun editorsShowNoXmake(): Boolean = false
}

/** The policy names the catalog defines, each once and in order; null while the catalog
 *  answers nothing at all. */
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

/** Wants to know when the xmake in use answered another catalog. What is read from the catalog
 *  changes with that answer while the file and the caret stay as they are. */
fun interface XMakeCatalogListener {
    fun catalogChanged()
}

/** The listeners of one source, kept for it. The source tells them once it recorded an answer
 *  that differs from the one before. */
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
