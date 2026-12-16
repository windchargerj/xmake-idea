package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.ExecutionScope
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.lang.xmake.script.modules.ModulePathUtils

internal class ProjectApiModelIndex private constructor(private val models: List<ApiModel>) {
    private val entriesByName = models.groupBy(ApiModel::name)
    // Composition order decides which declaration wins when multiple domains export a name.
    private val firstByFullName = buildMap {
        for (entry in models) putIfAbsent(entry.fullName, entry)
    }
    private val entriesByType = models.groupBy(ApiModel::type)
    private val configurationDomainEntries = models.filter { it.type is ApiType.DescriptionApi.ConfigurationDomainEntry }
    private val scriptCallables = scriptApis().filterNot { it.isModuleApi || it.isInstanceApi }

    // Callable modules contribute a path, but are never members of their own receiver.
    private val modulePaths = models.mapNotNullTo(linkedSetOf()) { it.modulePath }
    private val moduleFunctionsByPath = models
        .filter { it.isModuleApi && it.type !is ApiType.ScriptApi.CallableExtensionModule }
        .groupBy { it.modulePath!! }
    private val instanceApisByType = models.filter { it.isInstanceApi }.groupBy { it.instanceType!! }
    private val extensionModulesByName = models
        .filter { it.type is ApiType.ScriptApi.ExtensionModuleApi }
        .groupBy { it.modulePath!!.value }
    private val callableExtensionModules = entriesByType.keys
        .filterIsInstance<ApiType.ScriptApi.CallableExtensionModule>()
        .mapTo(linkedSetOf()) { it.modulePath.value }
    private val extensionModules = extensionModulesByName.keys + callableExtensionModules
    private val descriptionBuiltinModules = entriesByType.keys
        .filterIsInstance<ApiType.DescriptionApi.BuiltinModuleApi>()
        .mapTo(linkedSetOf()) { it.modulePath.value }
    private val scriptBuiltinModules = entriesByType.keys
        .filterIsInstance<ApiType.ScriptApi.BuiltinModuleApi>()
        .map { it.modulePath.value }
        .filterNotTo(linkedSetOf()) { it.startsWith(CORE_MODULE_PREFIX) }
    private val scriptModules = scriptBuiltinModules + extensionModules

    fun apiDeclarationModels(): List<ApiModel> = models

    fun findByName(name: String): List<ApiModel> = entriesByName[name] ?: emptyList()

    fun findByFullName(fullName: String): ApiModel? = firstByFullName[fullName]

    fun scriptApis(): List<ApiModel> = models.filter { it.isScriptApi }

    fun scriptTopLevelApiNames(): Set<String> =
        entriesOfType(ApiType.ScriptApi.TopLevelApi)
            .mapTo(mutableSetOf(), ApiModel::name)

    fun availableTopLevelCallables(context: ApiLookupView): List<ApiModel> {
        val candidates = context.possibleScopes.flatMap(::topLevelCandidatesIn).distinct()
        return candidates.filter { candidate ->
            ApiContextualAvailability.isAvailable(candidate, context) &&
                // Existing calls to deprecated aliases still resolve, but completion omits them.
                !candidate.isDeprecatedRootApi
        }
    }

    private fun topLevelCandidatesIn(scope: ExecutionScope): List<ApiModel> =
        when (scope.domain) {
            DomainKind.DESCRIPTION, DomainKind.CONFIGURATION -> buildList {
                addAll(entriesOfType(ApiType.DescriptionApi.GlobalInterface))
                addAll(configurationDomainEntries)
                addAll(entriesOfType(ApiType.DescriptionApi.NamespaceEntry))

                if (scope.isDescription && scope.isNamespaceRoot) {
                    addAll(entriesOfType(ApiType.DescriptionApi.NamespaceEnd))
                }
                val type = scope.descriptionApiScopeKind
                if (type != null && type != ConfigurationDomainType.UNKNOWN) {
                    if (scope.isConfiguration) addAll(entriesOfType(ApiType.DescriptionApi.ConfigurationDomainEnd(type)))
                    addAll(configurationItems(type))
                }
            }
            DomainKind.SCRIPT -> scriptCallables
            DomainKind.UNKNOWN -> emptyList()
        }

    private fun entriesOfType(type: ApiType): List<ApiModel> = entriesByType[type].orEmpty()

    fun moduleFunctions(modulePath: ModulePath, context: ApiLookupView): List<ApiModel> =
        moduleFunctionsByPath[modulePath].orEmpty().filter { ApiContextualAvailability.isAvailable(it, context) }

    fun instanceApis(instanceType: InstanceType, context: ApiLookupView): List<ApiModel> =
        instanceApisByType[instanceType].orEmpty().filter { ApiContextualAvailability.isAvailable(it, context) }

    fun instanceTypes(): Set<InstanceType> = instanceApisByType.keys

    fun findApiByQualifiedSelector(selector: QualifiedApiSelector, context: ApiLookupView): ApiModel? =
        when (selector) {
            is QualifiedApiSelector.ModuleFunction -> moduleFunctionsByPath[selector.modulePath]?.firstOrNull {
                it.name == selector.functionName && ApiContextualAvailability.isAvailable(it, context)
            }
            is QualifiedApiSelector.InstanceMethod -> instanceApisByType[selector.instanceType]?.firstOrNull {
                it.name == selector.methodName && ApiContextualAvailability.isAvailable(it, context)
            }
        }

    fun indexedModulePaths(): Set<ModulePath> = modulePaths

    fun extensionModulePaths(): Set<String> = extensionModules.toSet()

    fun descriptionBuiltinModulePaths(): Set<String> = descriptionBuiltinModules

    fun scriptBuiltinModulePaths(): Set<String> = scriptBuiltinModules

    fun visibleBuiltinModulePaths(context: ApiLookupView): Set<String> = when {
        context.hasScriptScope && context.includesEnvironmentBindings -> scriptBuiltinModules + descriptionBuiltinModules
        context.hasScriptScope -> scriptBuiltinModules
        context.includesEnvironmentBindings -> descriptionBuiltinModules
        else -> emptySet()
    }

    fun isBuiltinModule(modulePath: String, context: ApiLookupView): Boolean =
        modulePath in visibleBuiltinModulePaths(context)

    fun isBuiltinModulePath(path: String, context: ApiLookupView): Boolean {
        if (path.isBlank()) {
            return false
        }
        val visibleModules = visibleBuiltinModulePaths(context)
        return path in visibleModules || ModulePathUtils.childModules(visibleModules, path).isNotEmpty()
    }

    fun visibleChildModules(parentPath: String, context: ApiLookupView): List<String> {
        val visibleModules = when {
            context.hasScriptScope && context.includesEnvironmentBindings -> scriptModules + descriptionBuiltinModules
            context.hasScriptScope -> scriptModules
            else -> visibleBuiltinModulePaths(context)
        }
        return ModulePathUtils.childModules(visibleModules, parentPath)
    }

    fun extensionChildModules(parentPath: String): List<String> =
        ModulePathUtils.childModules(extensionModules, parentPath)

    fun hasExtensionModuleOrChildren(modulePath: String): Boolean =
        isExtensionModulePath(modulePath) || extensionChildModules(modulePath).isNotEmpty()

    fun importableModuleApis(modulePath: String): List<ApiModel> {
        val moduleApis = if (modulePath.isBlank()) {
            emptyList()
        } else {
            moduleFunctions(ModulePath(modulePath), ApiLookupView.SCRIPT_GLOBAL_ROOT)
        }
        return (extensionModulesByName[modulePath].orEmpty() + moduleApis)
            .distinctBy { it.fullName }
    }

    fun isExtensionModulePath(modulePath: String): Boolean =
        modulePath in extensionModules

    fun isCallableExtensionModule(modulePath: String): Boolean =
        modulePath in callableExtensionModules

    fun configurationItems(configurationDomainType: ConfigurationDomainType): List<ApiModel> {
        if (configurationDomainType == ConfigurationDomainType.UNKNOWN) {
            return emptyList()
        }
        return entriesOfType(ApiType.DescriptionApi.ConfigurationItem(configurationDomainType))
    }

    companion object {
        private const val CORE_MODULE_PREFIX = "core."

        fun build(models: List<ApiModel>): ProjectApiModelIndex = ProjectApiModelIndex(models.toList())
    }
}
