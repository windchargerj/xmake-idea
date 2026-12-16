package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.lua.psi.LuaFunctionBody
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
    private val owner: LuaFunctionBody? = null,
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
        fun atEntry(view: ApiLookupView): DescriptionScopeFlow? {
            if (view.possibleScopes.isEmpty()) return null
            val paths = view.possibleScopes.mapTo(linkedSetOf()) { scope ->
                val root = Path(ExecutionScope.Description(scope.root))
                if (scope.isConfiguration) Path(scope, parent = root) else root
            }
            return mergePaths(paths, view.primary.root)
        }

        private fun mergePaths(
            paths: Set<Path>,
            preferredRoot: DomainRoot,
            owner: LuaFunctionBody? = null,
        ): DescriptionScopeFlow {
            if (paths.size == 1) return DescriptionScopeFlow(paths, paths.single().root, owner)

            // Replacing a configuration never restores its predecessor. Merge configurations
            // with the same saved parent before counting independent namespace stacks.
            val (configurations, descriptions) = paths.partition { it.scope.isConfiguration }
            val joined = descriptions.toMutableSet()
            for ((parent, group) in configurations.groupBy { requireNotNull(it.parent) }) {
                joined += group.singleOrNull() ?: combineConfigurations(group, parent)
            }
            if (joined.size > MAX_PATHS) return DescriptionScopeFlow(summarize(joined), DomainRoot.Unknown, owner)

            // Prefer a surviving enclosing namespace independently of branch order.
            var root = preferredRoot
            while (root is DomainRoot.Namespace && joined.none { it.root == root }) root = root.parent
            if (joined.none { it.root == root }) root = joined.minBy { it.root.sortKey() }.root
            return DescriptionScopeFlow(joined, root, owner)
        }

        private val unknownRoot = Path(ExecutionScope.Description(DomainRoot.Unknown))
        private val unknownConfiguration = Path(
            ExecutionScope.Configuration(emptySet(), DomainRoot.Unknown), parent = unknownRoot
        )

        private fun summarize(paths: Collection<Path>): Set<Path> = buildSet {
            if (paths.any { it.inheritsCaller }) add(unknownRoot.copy(inheritsCaller = true))
            if (paths.any { it.scope.isDescription && !it.inheritsCaller }) add(unknownRoot)
            val configurations = paths.filter { it.scope.isConfiguration }
            if (configurations.isNotEmpty()) add(combineConfigurations(configurations, unknownRoot))
        }

        private fun combinedScope(
            configurations: List<ExecutionScope.Configuration>,
            root: DomainRoot,
        ): ExecutionScope.Configuration {
            // An empty kind set means any configuration, so it absorbs every known kind.
            val possible = if (configurations.any { it.possibleKinds.isEmpty() }) {
                emptySet()
            } else {
                configurations.flatMapTo(mutableSetOf()) { it.possibleKinds }
            }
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

    // A namespace saves the paths, but cannot change which function is running.
    val inheritedFrom: LuaFunctionBody? = owner?.takeIf { paths.any { path -> path.inheritsCaller } }

    fun enterFunction(body: LuaFunctionBody): DescriptionScopeFlow {
        val initial = paths.mapTo(mutableSetOf()) { it.withoutConfiguration().copy(inheritsCaller = true) }
        return DescriptionScopeFlow(initial, preferredRoot, body)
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
            return DescriptionScopeFlow(setOf(unknownRoot, unknownConfiguration), DomainRoot.Unknown, owner)
        }
        return transform { path ->
            val namespace = path.withoutConfiguration()
            if (opening != null && namespace.openedAt != opening) path else namespace.parent ?: path
        }
    }

    private inline fun transform(change: (Path) -> Path): DescriptionScopeFlow {
        paths.singleOrNull()?.let { path ->
            val next = change(path)
            return if (next == path) this else DescriptionScopeFlow(setOf(next), next.root, owner)
        }
        var preferred: DomainRoot? = null
        val result = paths.mapTo(linkedSetOf()) { path ->
            val next = change(path)
            if (path.root == preferredRoot) preferred = next.root
            next
        }
        if (result == paths) return this
        return DescriptionScopeFlow(result, requireNotNull(preferred), owner)
    }

    fun join(outcomes: List<DescriptionScopeFlow>): DescriptionScopeFlow {
        if (outcomes.isEmpty()) return this
        val alternatives = outcomes.flatMapTo(linkedSetOf()) { it.paths }
        return if (alternatives == paths) this else mergePaths(alternatives, preferredRoot, owner)
    }

    /** A saved region still encloses this state only if all paths retain its original openings. */
    fun retains(previous: DescriptionScopeFlow, start: Int): Boolean {
        val enclosing = previous.paths.singleOrNull()
        if (enclosing != null) return paths.all { it.ancestorAt(start) == enclosing }
        return paths.mapTo(mutableSetOf()) { it.ancestorAt(start) } == previous.paths
    }

    fun samePaths(other: DescriptionScopeFlow): Boolean = paths == other.paths

    val lookupView: ApiLookupView by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val path = paths.singleOrNull()
        if (path != null) ApiLookupView.Direct(path.scope)
        else branchView(mergeScopes(paths.mapTo(mutableSetOf()) { it.scope }))
    }

    // Merge branches within one invocation. Two different callers remain distinct even
    // if their configurations have the same root.
    fun scopesFor(caller: ExecutionScope): List<ExecutionScope> {
        if (inheritedFrom == null) return lookupView.possibleScopes
        if (paths.size == 1) return listOf(caller)
        val scopes = paths.mapTo(mutableSetOf()) { path ->
            if (path.inheritsCaller) caller else path.scope
        }
        return mergeScopes(scopes)
    }

    private fun mergeScopes(scopes: Set<ExecutionScope>): List<ExecutionScope> {
        if (scopes.size == 1) return scopes.toList()
        val groups = scopes.groupBy { it.root }
        return buildList {
            for (root in orderedRoots(groups.keys)) {
                val group = groups.getValue(root)
                val configurations = group.filterIsInstance<ExecutionScope.Configuration>()
                if (configurations.isNotEmpty()) add(combinedScope(configurations, root))
                group.filterNotTo(this) { it.isConfiguration }
            }
        }
    }

    fun scriptView(): ApiLookupView =
        branchView(orderedRoots(paths.map { it.root }.distinct()).map { ExecutionScope.Script(it) })

    private fun orderedRoots(roots: Collection<DomainRoot>) =
        roots.sortedWith(compareBy({ it != preferredRoot }, { it.sortKey() }))

    private fun branchView(possible: List<ExecutionScope>): ApiLookupView =
        if (possible.size == 1) ApiLookupView.Direct(possible.single()) else ApiLookupView.Branches(possible)

    fun describe(): String = lookupView.possibleScopes.joinToString(" or ") { scope ->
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
