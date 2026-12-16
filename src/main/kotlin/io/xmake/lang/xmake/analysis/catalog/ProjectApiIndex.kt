package io.xmake.lang.xmake.analysis.catalog

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

/** The API index of one project, built from the catalog xmake answered. One instance per
 *  project, reached through `project.xmakeApi`; nothing builds a second.
 *  Every query reads the index as it stands at the moment of the call: a catalog answer that
 *  lands between two queries is seen by the second, and one call never mixes two answers. */
@Service(Service.Level.PROJECT)
class ProjectApiIndex(private val project: Project) : ProjectApiSemantics {

    private val tracker = ApiCatalogTracker(project)

    override val apiModificationTracker: ModificationTracker get() = tracker

    internal fun catalogState(): CachedProjectApiIndex = tracker.current()

    private fun index(): ProjectApiModelIndex = catalogState().index

    /** Whether xmake answered the API dump with anything. Until it does, no API or builtin module
     *  name can be told from a typo. */
    override val isRuntimeCatalogReady: Boolean
        get() = catalogState().catalog?.knowsAnyApi == true

    // Scope discovery reads the runtime directly, without forcing a model index rebuild.
    override val projectScopeKinds: List<String>
        get() = catalogState().catalog?.environment?.projectScopeKinds.orEmpty()

    override val isProjectDescriptionLoaded: Boolean?
        get() = catalogState().catalog?.environment?.projectDescriptionLoaded

    override fun apiDeclarationModels(): List<ApiModel> = index().apiDeclarationModels()

    override fun apiDeclarationSnapshot(): ApiDeclarationSnapshot {
        val state = catalogState()
        return ApiDeclarationSnapshot(state.models, state.modificationCount)
    }

    override fun findByName(name: String): List<ApiModel> = index().findByName(name)

    override fun resolveQualifiedSelector(selector: QualifiedApiSelector, context: ApiLookupView): ApiResolutionResult =
        findApiByQualifiedSelector(selector, context)
            ?.let(ApiResolutionResult::Resolved)
            ?: ApiResolutionResult.NotFound

    override fun findByFullName(fullName: String): ApiModel? = index().findByFullName(fullName)

    override fun scriptTopLevelApiNames(): Set<String> = index().scriptTopLevelApiNames()

    override fun availableTopLevelCallables(context: ApiLookupView): List<ApiModel> = index().availableTopLevelCallables(context)

    fun moduleFunctions(modulePath: String, context: ApiLookupView): List<ApiModel> =
        if (modulePath.isBlank()) emptyList() else index().moduleFunctions(ModulePath(modulePath), context)

    override fun instanceApis(instanceType: InstanceType, context: ApiLookupView): List<ApiModel> = index().instanceApis(instanceType, context)

    override fun instanceTypes(): Set<InstanceType> = index().instanceTypes()

    fun findApiByQualifiedSelector(selector: QualifiedApiSelector, context: ApiLookupView): ApiModel? = index().findApiByQualifiedSelector(selector, context)

    fun indexedModulePaths(): Set<String> = index().indexedModulePaths().mapTo(mutableSetOf()) { it.value }

    fun extensionModulePaths(): Set<String> = index().extensionModulePaths()

    fun descriptionBuiltinModulePaths(): Set<String> = index().descriptionBuiltinModulePaths()

    fun scriptBuiltinModulePaths(): Set<String> = index().scriptBuiltinModulePaths()

    override fun visibleBuiltinModulePaths(context: ApiLookupView): Set<String> = index().visibleBuiltinModulePaths(context)

    override fun isBuiltinModule(identifier: String, context: ApiLookupView): Boolean = index().isBuiltinModule(identifier, context)

    override fun isBuiltinModulePath(modulePath: String, context: ApiLookupView): Boolean = index().isBuiltinModulePath(modulePath, context)

    fun visibleChildModules(parentPath: String, context: ApiLookupView): List<String> = index().visibleChildModules(parentPath, context)

    override fun extensionChildModules(parentPath: String): List<String> = index().extensionChildModules(parentPath)

    override fun hasExtensionModuleOrChildren(modulePath: String): Boolean = index().hasExtensionModuleOrChildren(modulePath)

    override fun importableModuleApis(modulePath: String): List<ApiModel> = index().importableModuleApis(modulePath)

    override fun isExtensionModulePath(modulePath: String): Boolean = index().isExtensionModulePath(modulePath)

    override fun isCallableExtensionModule(modulePath: String): Boolean = index().isCallableExtensionModule(modulePath)

    fun configurationItems(configurationDomainType: ConfigurationDomainType): List<ApiModel> = index().configurationItems(configurationDomainType)

    /** A name is a module only when the catalog knows a builtin module of that name; no other
     *  type is synthesized. */
    override fun resolveType(identifier: String, context: ApiLookupView): XMakeType? =
        if (isBuiltinModule(identifier, context)) XMakeType.Module(ModulePath(identifier)) else null
}

/** A replacement source can reuse a revision. The selected environment can also change
 *  while the runtime still has no answer. Neither transition requires building any models. */
private class ApiCatalogTracker(private val project: Project) : ModificationTracker {
    @Volatile private var latest: CachedProjectApiIndex? = null

    override fun getModificationCount(): Long = current().modificationCount

    fun current(): CachedProjectApiIndex {
        val source = project.xmakeCatalogSource
        latest?.takeIf { it.matches(source, source.apiCatalog()) }?.let { return it }

        return synchronized(this) {
            // Re-read under the lock so a slow reader cannot publish an older snapshot.
            val current = project.xmakeCatalogSource
            val snapshot = current.apiCatalog()
            val previous = latest
            if (previous != null && previous.matches(current, snapshot)) return@synchronized previous
            val count = previous?.let { Math.incrementExact(it.modificationCount) } ?: snapshot.revision.value
            CachedProjectApiIndex(current, snapshot, count).also { latest = it }
        }
    }
}

internal class CachedProjectApiIndex(
    val source: XMakeCatalogSource,
    val runtimeCatalog: CatalogSnapshot<XMakeApiCatalog>,
    val modificationCount: Long,
) {
    private val allowHostFallback = source.allowHostFallback
    private val localProjectDirectory = source.localProjectDirectory

    val state by lazy { ProjectApiModelComposition.compose(runtimeCatalog) }
    val index by lazy { ProjectApiModelIndex.build(state.models) }

    fun matches(source: XMakeCatalogSource, snapshot: CatalogSnapshot<XMakeApiCatalog>): Boolean =
        this.source === source &&
            runtimeCatalog.revision == snapshot.revision &&
            runtimeCatalog == snapshot &&
            allowHostFallback == source.allowHostFallback &&
            localProjectDirectory == source.localProjectDirectory

    val catalog: XMakeApiCatalog?
        get() = (runtimeCatalog as? CatalogSnapshot.Ready)?.value

    val models: List<ApiModel>
        get() = state.models

    val revision: Long
        get() = runtimeCatalog.revision.value
}
