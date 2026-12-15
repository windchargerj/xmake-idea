package io.xmake.lang.xmake.catalog

@JvmInline
value class CatalogRevision(val value: Long) {
    init {
        require(value >= 0) { "Catalog revision must not be negative" }
    }

    fun next(): CatalogRevision {
        check(value < Long.MAX_VALUE) { "Catalog revision overflow" }
        return CatalogRevision(value + 1)
    }

    companion object {
        val INITIAL = CatalogRevision(0)
    }
}

/**
 * Immutable knowledge state for one independently revised catalog payload.
 *
 * Revision and readiness are plugin-local contracts rather than Xmake runtime semantics. Payloads
 * supplied as [Ready] must themselves be immutable values.
 */
sealed interface CatalogSnapshot<out T> {
    val revision: CatalogRevision

    data class Unavailable(
        override val revision: CatalogRevision = CatalogRevision.INITIAL,
    ) : CatalogSnapshot<Nothing>

    data class Ready<T>(
        val value: T,
        override val revision: CatalogRevision,
    ) : CatalogSnapshot<T>
}

/** The one transition a catalog source performs, shared by the API and the policy source: an
 *  answer equal to the previous one keeps the revision, a different one advances it. A failed
 *  refresh is no transition; the source keeps serving the previous snapshot. */
object CatalogSnapshotTransitions {
    fun <T> ready(
        previous: CatalogSnapshot<T>,
        value: T,
    ): CatalogSnapshot.Ready<T> {
        if (previous is CatalogSnapshot.Ready && previous.value == value) return previous
        return CatalogSnapshot.Ready(value, previous.revision.next())
    }
}
