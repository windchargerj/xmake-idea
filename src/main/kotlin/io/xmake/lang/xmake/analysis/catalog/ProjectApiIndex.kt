package io.xmake.lang.xmake.analysis.catalog

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.projectScopeKinds
import io.xmake.lang.xmake.analysis.resolution.ApiResolutionResult
import io.xmake.lang.xmake.analysis.resolution.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.api.ApiModel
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

    @Volatile private var cachedState: CachedProjectApiIndex? = null

    private val runtimeCatalogModificationTracker = ModificationTracker {
        currentState().modificationCount
    }

    override val apiModificationTracker: ModificationTracker
        get() = runtimeCatalogModificationTracker

    private val lock = Any()

    private fun currentState(): CachedProjectApiIndex {
        val source = project.xmakeCatalogSource
        val snapshot = source.apiCatalog()
        cachedState?.takeIf { it.source === source && it.runtimeCatalog == snapshot }?.let { return it }

        return synchronized(lock) {
            // Read again once we own the lock, so an older reader cannot replace newer work.
            val currentSource = project.xmakeCatalogSource
            val currentSnapshot = currentSource.apiCatalog()
            val previous = cachedState
            if (previous != null && previous.source === currentSource && previous.runtimeCatalog == currentSnapshot) {
                return@synchronized previous
            }

            // Answer from one snapshot. If it changes during the build, the next read rebuilds.
            val state = ProjectApiModelComposition.compose(currentSnapshot)
            CachedProjectApiIndex(
                source = currentSource,
                state = state,
                index = ProjectApiModelIndex.build(state.models),
                modificationCount = previous?.modificationCount?.let { Math.incrementExact(it) } ?: state.revision,
            ).also { cachedState = it }
        }
    }

    internal fun catalogState(): CachedProjectApiIndex = currentState()

    private fun index(): ProjectApiModelIndex = currentState().index

    /** Whether xmake answered the API dump with anything. Until it does, no API or builtin module
     *  name can be told from a typo. */
    override val isRuntimeCatalogReady: Boolean
        get() = (currentState().runtimeCatalog as? CatalogSnapshot.Ready)?.value?.knowsAnyApi == true

    override val projectScopeKinds: List<String>
        get() = projectScopeKinds(project)

    override val isProjectDescriptionLoaded: Boolean?
        get() = (currentState().runtimeCatalog as? CatalogSnapshot.Ready)
            ?.value
            ?.environment
            ?.projectDescriptionLoaded

    override fun apiDeclarationModels(): List<ApiModel> = index().apiDeclarationModels()

    override fun apiDeclarationSnapshot(): ApiDeclarationSnapshot {
        val state = currentState()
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

internal class CachedProjectApiIndex(
    val source: XMakeCatalogSource,
    val state: ProjectApiCatalogState,
    val index: ProjectApiModelIndex,
    val modificationCount: Long,
) {
    val models: List<ApiModel>
        get() = state.models

    val runtimeCatalog
        get() = state.runtimeCatalog

    val revision: Long
        get() = state.revision
}
