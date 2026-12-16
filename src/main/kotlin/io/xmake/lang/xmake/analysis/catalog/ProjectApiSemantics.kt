package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.analysis.lookup.projectScopeKinds

import com.intellij.openapi.util.ModificationTracker
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.instances.InstanceType

/** What the project's API catalog answers. One instance per project: the [ProjectApiIndex],
 *  which reads the catalog xmake answered at the moment each query is asked. */
internal interface ProjectApiSemantics {
    /** Changes whenever the catalog behind the answers changes. */
    val apiModificationTracker: ModificationTracker

    /** Whether xmake answered the API dump. */
    val isRuntimeCatalogReady: Boolean

    val projectScopeKinds: List<String>

    val isProjectDescriptionLoaded: Boolean?

    fun apiDeclarationModels(): List<ApiModel>

    fun apiDeclarationSnapshot(): ApiDeclarationSnapshot

    fun findByName(name: String): List<ApiModel>

    fun findByFullName(fullName: String): ApiModel?

    fun scriptTopLevelApiNames(): Set<String>

    fun resolveQualifiedSelector(selector: QualifiedApiSelector, context: ApiLookupView): ApiResolutionResult

    fun visibleBuiltinModulePaths(context: ApiLookupView): Set<String>

    fun isBuiltinModule(identifier: String, context: ApiLookupView): Boolean

    fun isBuiltinModulePath(modulePath: String, context: ApiLookupView): Boolean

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
 *  [ProjectApiSemantics.apiModificationTracker] they belong to. */
data class ApiDeclarationSnapshot(
    val models: List<ApiModel>,
    val modificationCount: Long,
)
