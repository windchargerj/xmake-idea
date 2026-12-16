package io.xmake.lang.xmake.analysis.catalog

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.ProjectApiSnapshot
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

/** The API index of one project, built from the catalog xmake answered. One instance per
 *  project, reached through `project.xmakeAnalysis.catalog`; nothing builds a second.
 *  Every query reads the index as it stands at the moment of the call: a catalog answer that
 *  lands between two queries is seen by the second, and one call never mixes two answers. */
internal class ProjectApiIndex(project: Project) : ProjectApiCatalog {

    private val tracker = ApiCatalogTracker(project)

    override val apiModificationTracker: ModificationTracker get() = tracker

    override val snapshot: ProjectApiSnapshot get() = tracker.current().snapshot

    override fun <T> withSnapshot(query: () -> T): T = tracker.withSnapshot(query)

    private fun catalogState(): CachedProjectApiIndex = tracker.current()

    private fun index(): ProjectApiModelIndex = catalogState().index

    /** Whether xmake answered the API dump with anything. Until it does, no API or builtin module
     *  name can be told from a typo. */
    override val isRuntimeCatalogReady: Boolean
        get() = catalogState().catalog?.knowsAnyApi == true

    // Scope discovery reads the runtime directly, without forcing a model index rebuild.
    override val projectScopeKinds: List<String>
        get() = snapshot.environment?.projectScopeKinds.orEmpty()

    override val sandboxBuiltinNames: Set<String>
        get() = index().sandboxBuiltinNames

    override fun apiDeclarationModels(): List<ApiModel> = index().apiDeclarationModels()

    override fun apiDeclarationSnapshot(): ApiDeclarationSnapshot {
        val state = catalogState()
        return ApiDeclarationSnapshot(state.models, state.modificationCount)
    }

    override fun findByName(name: String): List<ApiModel> = index().findByName(name)

    override fun resolveQualifiedSelector(selector: QualifiedApiSelector, context: ApiLookupView): ApiModel? =
        index().findApiByQualifiedSelector(selector, context)

    override fun findByFullName(fullName: String): ApiModel? = index().findByFullName(fullName)

    override fun scriptTopLevelApiNames(): Set<String> = index().scriptTopLevelApiNames()

    override fun availableTopLevelCallables(context: ApiLookupView): List<ApiModel> = index().availableTopLevelCallables(context)

    override fun moduleFunctions(modulePath: String, context: ApiLookupView): List<ApiModel> =
        if (modulePath.isBlank()) emptyList() else index().moduleFunctions(ModulePath(modulePath), context)

    override fun instanceApis(instanceType: InstanceType, context: ApiLookupView): List<ApiModel> = index().instanceApis(instanceType, context)

    override fun instanceTypes(): Set<InstanceType> = index().instanceTypes()

    override fun visibleBuiltinModulePaths(context: ApiLookupView): Set<String> = index().visibleBuiltinModulePaths(context)

    override fun isBuiltinModule(identifier: String, context: ApiLookupView): Boolean = index().isBuiltinModule(identifier, context)

    override fun isBuiltinModulePath(modulePath: String, context: ApiLookupView): Boolean = index().isBuiltinModulePath(modulePath, context)

    override fun visibleChildModules(parentPath: String, context: ApiLookupView): List<String> = index().visibleChildModules(parentPath, context)

    override fun extensionChildModules(parentPath: String): List<String> = index().extensionChildModules(parentPath)

    override fun hasExtensionModuleOrChildren(modulePath: String): Boolean = index().hasExtensionModuleOrChildren(modulePath)

    override fun importableModuleApis(modulePath: String): List<ApiModel> = index().importableModuleApis(modulePath)

    override fun isExtensionModulePath(modulePath: String): Boolean = index().isExtensionModulePath(modulePath)

    override fun isCallableExtensionModule(modulePath: String): Boolean = index().isCallableExtensionModule(modulePath)

    /** A name is a module only when the catalog knows a builtin module of that name; no other
     *  type is synthesized. */
    override fun resolveType(identifier: String, context: ApiLookupView): XMakeType? =
        if (isBuiltinModule(identifier, context)) XMakeType.Module(ModulePath(identifier)) else null
}

/** A replacement source can reuse a revision. The selected environment can also change
 *  while the runtime still has no answer. Neither transition requires building any models. */
private class ApiCatalogTracker(private val project: Project) : ModificationTracker {
    private var latest: CachedProjectApiIndex? = null
    private val reading = ScopedValue.newInstance<CachedProjectApiIndex>()

    // CachedValue reads its dependency stamps after the provider returns. Bind the whole
    // lookup, including those reads, without retaining a file or a callback in the index.
    fun <T> withSnapshot(query: () -> T): T {
        if (reading.isBound) return query()
        return ScopedValue.where(reading, current()).call<T, RuntimeException> { query() }
    }

    override fun getModificationCount(): Long = current().modificationCount

    fun current(): CachedProjectApiIndex =
        if (reading.isBound) reading.get() else observe(project.xmakeCatalogSource)

    // Order the single publication read and its generation assignment together. Service
    // lookup, PSI queries and lazy model construction all run outside this short section.
    @Synchronized
    private fun observe(source: XMakeCatalogSource): CachedProjectApiIndex {
        val previous = latest
        val snapshot = source.apiSnapshot()
        if (previous != null && previous.source === source && previous.snapshot == snapshot) return previous

        val count = previous?.let { Math.incrementExact(it.modificationCount) } ?: snapshot.catalog.revision.value
        return CachedProjectApiIndex(source, snapshot, count).also { latest = it }
    }
}

private class CachedProjectApiIndex(
    val source: XMakeCatalogSource,
    val snapshot: ProjectApiSnapshot,
    val modificationCount: Long,
) {
    private val state by lazy { ProjectApiModelComposition.compose(snapshot.catalog) }
    val index by lazy { ProjectApiModelIndex.build(state.models) }

    val catalog: XMakeApiCatalog?
        get() = (snapshot.catalog as? CatalogSnapshot.Ready)?.value

    val models: List<ApiModel>
        get() = state.models
}
