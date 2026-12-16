package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword

/** A namespace saves the whole path. A configuration replaces only its predecessor at that root. */
internal class DescriptionScopeFlow private constructor(
    private val paths: Set<Path>,
    private val preferredRoot: DomainRoot,
) {
    private data class Path(
        val scope: ExecutionScope,
        val openedAt: Int = -1,
        val parent: Path? = null,
        val recovered: Boolean = false,
        val inheritsCaller: Boolean = false,
    ) {
        val root get() = scope.root

        fun withoutConfiguration(): Path = when {
            scope.isConfiguration -> requireNotNull(parent)
            inheritsCaller -> copy(inheritsCaller = false)
            else -> this
        }

        fun ancestorAt(offset: Int): Path {
            var path = this
            while (path.openedAt > offset) path = path.parent ?: break
            return path
        }
    }

    companion object {
        // Independent conditional namespace entries can double the number of stacks at each join.
        // Keep the union of current environments when their saved parents no longer fit.
        private const val MAX_PATHS = 32

        val global = DescriptionScopeFlow(setOf(Path(ExecutionScope.Description())), DomainRoot.Global)
        /** Start an execution with the caller's resolved roots. Source offsets and saved
         *  ranges belong to the caller and cannot be reused in this block. */
        fun atEntry(view: ApiLookupView): DescriptionScopeFlow {
            val paths = view.possibleScopes.mapTo(linkedSetOf()) { scope ->
                val root = Path(ExecutionScope.Description(scope.root))
                if (scope.isConfiguration) Path(scope, parent = root) else root
            }
            return DescriptionScopeFlow(paths, view.primary.root)
        }

        private val unknownRoot = Path(ExecutionScope.Description(DomainRoot.Unknown))
        private val unknownConfiguration = Path(
            ExecutionScope.Configuration(emptySet(), DomainRoot.Unknown), parent = unknownRoot
        )

        private fun summarize(paths: Collection<Path>): DescriptionScopeFlow {
            val summary = buildSet {
                if (paths.any { it.inheritsCaller }) add(unknownRoot.copy(inheritsCaller = true))
                if (paths.any { it.scope.isDescription && !it.inheritsCaller }) add(unknownRoot)
                val configurations = paths.filter { it.scope.isConfiguration }
                if (configurations.isNotEmpty()) {
                    add(combineConfigurations(configurations, unknownRoot))
                }
            }
            return DescriptionScopeFlow(summary, DomainRoot.Unknown)
        }

        private fun combinedScope(
            configurations: List<ExecutionScope.Configuration>,
            root: DomainRoot,
        ): ExecutionScope.Configuration {
            val kinds = configurations.map { it.possibleKinds }
            val possible = if (kinds.any { it.isEmpty() }) emptySet() else kinds.flatten().toSet()
            return ExecutionScope.Configuration(possible, root)
        }

        private fun combineConfigurations(paths: List<Path>, parent: Path): Path {
            return Path(
                combinedScope(paths.map { it.scope as ExecutionScope.Configuration }, parent.root),
                openedAt = paths.maxOf { it.openedAt },
                parent = parent,
                recovered = paths.any { it.recovered },
            )
        }
    }

    val evidence: DomainEvidenceSource
        get() = if (paths.any { it.recovered }) DomainEvidenceSource.RECOVERED else DomainEvidenceSource.PARSED

    fun canClose(kind: ConfigurationScopeKind): Boolean = paths.any { path ->
        val scope = path.scope
        path.inheritsCaller ||
            scope is ExecutionScope.Configuration && (scope.possibleKinds.isEmpty() || kind in scope.possibleKinds)
    }

    val hasNamespace: Boolean get() = paths.any { it.root != DomainRoot.Global }

    // If an entry in a function is optional, its skipped path still depends on the caller.
    val inheritsCaller: Boolean get() = paths.any { it.inheritsCaller }

    fun enterFunction(): DescriptionScopeFlow = transform {
        it.withoutConfiguration().copy(inheritsCaller = true)
    }

    fun configure(entry: XMakeConfigurationEntryCall, offset: Int): DescriptionScopeFlow = transform { path ->
        val scope = ExecutionScope.Configuration(setOf(entry.scopeKind), path.root)
        Path(scope, offset, path.withoutConfiguration(), entry.isRecoveredScope)
    }

    fun clearConfiguration(): DescriptionScopeFlow = transform { it.withoutConfiguration() }

    fun enterNamespace(name: String?, offset: Int): DescriptionScopeFlow = transform { path ->
        // A known suffix cannot qualify a declaration when its enclosing path has been lost.
        val root = if (path.root == DomainRoot.Unknown) {
            DomainRoot.Unknown
        } else {
            DomainRoot.Namespace(name, path.root, name ?: "<dynamic>@$offset")
        }
        Path(ExecutionScope.Description(root), offset, path)
    }

    // An unmatched namespace_end on another path leaves that path's configuration alone.
    fun beforeNamespaceEnd(): DescriptionScopeFlow = transform {
        if (it.root == DomainRoot.Global) it else it.withoutConfiguration()
    }

    fun leaveNamespace(opening: Int? = null): DescriptionScopeFlow {
        if (opening == null && paths.any { it.withoutConfiguration() == unknownRoot }) {
            // The discarded stack may restore either a description or an arbitrary configuration.
            return DescriptionScopeFlow(setOf(unknownRoot, unknownConfiguration), DomainRoot.Unknown)
        }
        return transform { path ->
            val namespace = path.withoutConfiguration()
            if (opening != null && namespace.openedAt != opening) path else namespace.parent ?: path
        }
    }

    private inline fun transform(change: (Path) -> Path): DescriptionScopeFlow {
        var preferred: DomainRoot? = null
        val result = paths.mapTo(linkedSetOf()) { path ->
            val next = change(path)
            if (path.root == preferredRoot) preferred = next.root
            next
        }
        if (result == paths) return this
        return DescriptionScopeFlow(result, requireNotNull(preferred))
    }

    fun join(outcomes: List<DescriptionScopeFlow>): DescriptionScopeFlow {
        val alternatives = outcomes.flatMapTo(linkedSetOf()) { it.paths }
        if (alternatives == paths) return this
        // A replacement never restores the previous configuration. Fold repeated optional entries
        // at the same parent immediately, but keep the path that skipped the entry.
        val joined = buildSet {
            val configurations = alternatives.filter { it.scope.isConfiguration }
            alternatives.filterTo(this) { it.scope.isDescription }
            for ((parent, group) in configurations.groupBy { requireNotNull(it.parent) }) {
                add(group.singleOrNull() ?: combineConfigurations(group, parent))
            }
        }
        if (joined.size > MAX_PATHS) return summarize(joined)

        // Prefer a surviving enclosing namespace for presentation, independently of branch order.
        var root = preferredRoot
        while (root is DomainRoot.Namespace && joined.none { it.root == root }) root = root.parent
        if (joined.none { it.root == root }) root = joined.minBy { it.root.sortKey() }.root
        return DescriptionScopeFlow(joined, root)
    }

    /** A saved region still encloses this state only if all paths retain its original openings. */
    fun retains(previous: DescriptionScopeFlow, start: Int): Boolean =
        paths.mapTo(mutableSetOf()) { it.ancestorAt(start) } == previous.paths

    fun samePaths(other: DescriptionScopeFlow): Boolean = paths == other.paths

    // Join branches within each call separately. More callers can add evidence but never
    // replace a previous caller's evidence during recursive propagation.
    fun lookupFromCallers(callers: Set<ExecutionScope>): ApiLookupView {
        val scopes = callers.flatMapTo(linkedSetOf()) { lookupView(it).possibleScopes }
        return ApiLookupView.Callers(scopes.sortedWith(scopeOrder))
    }

    // Consecutive statements often have exactly the same incoming flow.
    private val directView by lazy(LazyThreadSafetyMode.PUBLICATION) { lookupView(null) }

    fun lookupView(): ApiLookupView = directView

    private fun lookupView(caller: ExecutionScope?): ApiLookupView {
        val scopes = paths.mapTo(linkedSetOf()) { path ->
            if (path.inheritsCaller && caller != null) caller else path.scope
        }
        val groups = scopes.groupBy { it.root }
        val possible = orderedRoots(groups.keys).flatMap { root ->
            val group = groups.getValue(root)
            val configurations = group.filterIsInstance<ExecutionScope.Configuration>()
            buildList {
                if (configurations.isNotEmpty()) add(combinedScope(configurations, root))
                group.filterNotTo(this) { it.isConfiguration }
            }
        }
        return branchView(possible)
    }

    fun scriptView(): ApiLookupView =
        branchView(orderedRoots(paths.map { it.root }.distinct()).map { ExecutionScope.Script(it) })

    private fun orderedRoots(roots: Collection<DomainRoot>) =
        roots.sortedWith(compareBy({ it != preferredRoot }, { it.sortKey() }))

    private fun branchView(possible: List<ExecutionScope>): ApiLookupView =
        if (possible.size == 1) ApiLookupView.Direct(possible.single()) else ApiLookupView.Branches(possible)

    fun describe(): String = lookupView().possibleScopes.joinToString(" or ") { scope ->
        when (scope) {
            is ExecutionScope.Configuration -> {
                val kinds = scope.possibleKinds.map { it.toDescriptionKeyword() }.sorted()
                "configuration domain (${kinds.joinToString(" or ")})"
            }
            else -> if (scope.isNamespaceRoot) "Description domain (namespace)" else "Description domain (global)"
        }
    }
}

// Keep the primary scope stable when callers are reordered.
internal val scopeOrder: Comparator<ExecutionScope> = compareBy(
    { it.domain.scopePriority },
    { scope ->
        (scope as? ExecutionScope.Configuration)?.possibleKinds
            ?.map { it.toDescriptionKeyword() }?.sorted()?.joinToString("|").orEmpty()
    },
    { it.root.sortKey() },
)

private fun DomainRoot.sortKey(): String = when (this) {
    DomainRoot.Global -> "global"
    is DomainRoot.Namespace -> "namespace:${identityPath.joinToString("/")}"
    DomainRoot.Unknown -> "unknown"
}
