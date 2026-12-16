package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.modules.path.ModulePathUtils
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

internal class ProjectApiModelIndex private constructor(private val entries: List<ApiModel>) {
    private val entriesByName = entries.groupBy(ApiModel::name)
    private val entriesByType = entries.groupBy(ApiModel::type)
    private val configurationDomainEntries = entries.filter { it.type is ApiType.DescriptionApi.ConfigurationDomainEntry }
    private val moduleApisByPath = entries.filter { it.isModuleApi }.groupBy { it.modulePath!! }
    private val instanceApisByType = entries.filter { it.isInstanceApi }.groupBy { it.instanceType!! }

    private val extensionModulesByName = entries
        .filter { it.type is ApiType.ScriptApi.ExtensionModuleApi }
        .groupBy { it.modulePath!!.value }
    private val callableExtensionModules = entries
        .filter { it.type is ApiType.ScriptApi.CallableExtensionModule }
        .mapNotNullTo(mutableSetOf()) { it.modulePath?.value }
    private val descriptionBuiltinModules = entries
        .filter { it.type is ApiType.DescriptionApi.BuiltinModuleApi }
        .groupBy { it.modulePath!!.value }.keys
    private val scriptBuiltinModules = entries
        .filter { it.type is ApiType.ScriptApi.BuiltinModuleApi && !it.modulePath!!.value.startsWith(CORE_MODULE_PREFIX) }
        .groupBy { it.modulePath!!.value }.keys

    fun apiDeclarationModels(): List<ApiModel> = entries

    fun findByName(name: String): List<ApiModel> = entriesByName[name] ?: emptyList()

    fun findByFullName(fullName: String): ApiModel? = entries.firstOrNull { it.fullName == fullName }

    fun scriptApis(): List<ApiModel> = entries.filter { it.isScriptApi }

    fun scriptTopLevelApiNames(): Set<String> =
        entriesOfType(ApiType.ScriptApi.TopLevelApi)
            .mapTo(mutableSetOf(), ApiModel::name)

    fun availableTopLevelCallables(context: ApiLookupView): List<ApiModel> {
        val candidates = context.scopes().flatMap(::topLevelCandidatesIn).distinct()
        return candidates.filter { candidate ->
            ApiContextualAvailability.isAvailable(candidate, context) &&
                !candidate.isModuleApi &&
                !candidate.isInstanceApi &&
                // Existing calls to deprecated aliases still resolve, but completion omits them.
                !candidate.isDeprecatedRootApi
        }
    }

    private fun topLevelCandidatesIn(scope: ApiLookupView): List<ApiModel> =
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
            DomainKind.SCRIPT -> scriptApis()
            DomainKind.UNKNOWN -> emptyList()
        }

    private fun entriesOfType(type: ApiType): List<ApiModel> = entriesByType[type].orEmpty()

    fun moduleFunctions(modulePath: ModulePath, context: ApiLookupView): List<ApiModel> {
        val candidates = moduleApisByPath[modulePath].orEmpty()
            .filterNot { it.type is ApiType.ScriptApi.CallableExtensionModule }
        return candidates.filter { ApiContextualAvailability.isAvailable(it, context) }
    }

    fun instanceApis(instanceType: InstanceType, context: ApiLookupView): List<ApiModel> {
        val apis = instanceApisByType[instanceType].orEmpty()
        return apis.filter { ApiContextualAvailability.isAvailable(it, context) }
    }

    fun instanceTypes(): Set<InstanceType> = instanceApisByType.keys

    fun findApiByQualifiedSelector(selector: QualifiedApiSelector, context: ApiLookupView): ApiModel? {
        return when (selector) {
            is QualifiedApiSelector.ModuleFunction -> moduleFunctions(selector.modulePath, context)
                .firstOrNull { it.name == selector.functionName }

            is QualifiedApiSelector.InstanceMethod -> instanceApis(selector.instanceType, context)
                .firstOrNull { it.name == selector.methodName }
        }
    }

    fun indexedModulePaths(): Set<ModulePath> = moduleApisByPath.keys

    fun extensionModulePaths(): Set<String> =
        extensionModulesByName.keys + callableExtensionModules

    fun descriptionBuiltinModulePaths(): Set<String> = descriptionBuiltinModules

    fun scriptBuiltinModulePaths(): Set<String> = scriptBuiltinModules

    fun visibleBuiltinModulePaths(context: ApiLookupView): Set<String> = when (context.domain) {
        DomainKind.SCRIPT -> scriptBuiltinModulePaths()
        DomainKind.DESCRIPTION, DomainKind.CONFIGURATION -> descriptionBuiltinModulePaths()
        DomainKind.UNKNOWN -> emptySet()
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
        val visibleModules = buildSet {
            addAll(visibleBuiltinModulePaths(context))
            if (context.isScript) {
                addAll(extensionModulePaths())
            }
        }
        return ModulePathUtils.childModules(visibleModules, parentPath)
    }

    fun extensionChildModules(parentPath: String): List<String> =
        ModulePathUtils.childModules(extensionModulePaths(), parentPath)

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
        modulePath in extensionModulesByName || modulePath in callableExtensionModules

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
