package io.xmake.lang.xmake.analysis.catalog

import com.intellij.openapi.util.ModificationTracker
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.ProjectApiSnapshot
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.instances.InstanceType

/** Queries the latest runtime catalog for this project. */
internal interface ProjectApiCatalog {
    /** Project paths and runtime facts without materializing the API index. */
    val snapshot: ProjectApiSnapshot

    /** Nested synchronous queries and cache dependency checks share one publication. */
    fun <T> withSnapshot(query: () -> T): T

    /** Changes whenever the catalog behind the answers changes. */
    val apiModificationTracker: ModificationTracker

    /** Whether xmake answered the API dump. */
    val isRuntimeCatalogReady: Boolean

    val projectScopeKinds: List<String>

    /** Globals already bound when a sandboxed module starts, including builtin module tables. */
    val sandboxBuiltinNames: Set<String>

    fun apiDeclarationModels(): List<ApiModel>

    fun apiDeclarationSnapshot(): ApiDeclarationSnapshot

    fun findByName(name: String): List<ApiModel>

    fun findByFullName(fullName: String): ApiModel?

    fun scriptTopLevelApiNames(): Set<String>

    fun resolveQualifiedSelector(selector: QualifiedApiSelector, context: ApiLookupView): ApiModel?

    fun visibleBuiltinModulePaths(context: ApiLookupView): Set<String>

    fun isBuiltinModule(identifier: String, context: ApiLookupView): Boolean

    fun isBuiltinModulePath(modulePath: String, context: ApiLookupView): Boolean

    fun moduleFunctions(modulePath: String, context: ApiLookupView): List<ApiModel>

    fun visibleChildModules(parentPath: String, context: ApiLookupView): List<String>

    fun extensionChildModules(parentPath: String): List<String>

    fun hasExtensionModuleOrChildren(modulePath: String): Boolean

    fun importableModuleApis(modulePath: String): List<ApiModel>

    fun isExtensionModulePath(modulePath: String): Boolean

    fun isCallableExtensionModule(modulePath: String): Boolean

    fun availableTopLevelCallables(context: ApiLookupView): List<ApiModel>

    fun instanceApis(instanceType: InstanceType, context: ApiLookupView): List<ApiModel>

    fun instanceTypes(): Set<InstanceType>

    /** A name is a module only when the catalog knows a builtin module of that name; no other
     *  type is synthesized. */
    fun resolveType(identifier: String, context: ApiLookupView): XMakeType?
}

/** The project's API models together with the [modificationCount] of
 *  [ProjectApiCatalog.apiModificationTracker] they belong to. */
data class ApiDeclarationSnapshot(
    val models: List<ApiModel>,
    val modificationCount: Long,
)
