package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.analysis.context.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.resolution.QualifiedApiSelector
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.modules.path.ModulePathUtils
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

private data class ProjectApiModelIndexData(
    val entries: List<ApiModel>,
    val entriesByName: Map<String, List<ApiModel>>,
    val entriesByType: Map<ApiType, List<ApiModel>>,
    val configurationDomainEntries: List<ApiModel>,
    val moduleApisByPath: Map<ModulePath, List<ApiModel>>,
    val instanceApisByType: Map<InstanceType, List<ApiModel>>,
    val extensionModulesByName: Map<String, List<ApiModel>>,
    val callableExtensionModules: Set<String>,
    val descriptionBuiltinModulesByName: Map<String, List<ApiModel>>,
    val scriptBuiltinModulesByName: Map<String, List<ApiModel>>
)

internal class ProjectApiModelIndex private constructor(private val data: ProjectApiModelIndexData) {

    fun apiDeclarationModels(): List<ApiModel> = data.entries

    fun findByName(name: String): List<ApiModel> = data.entriesByName[name] ?: emptyList()

    fun findByFullName(fullName: String): ApiModel? = data.entries.firstOrNull { it.fullName == fullName }

    fun scriptApis(): List<ApiModel> = data.entries.filter { it.isScriptApi }

    fun scriptTopLevelApiNames(): Set<String> =
        data.entriesByType[ApiType.ScriptApi.TopLevelApi].orEmpty()
            .mapTo(mutableSetOf(), ApiModel::name)

    fun availableTopLevelCallables(context: ApiLookupView): List<ApiModel> {
        val candidates = context.scopes().flatMap { scope -> topLevelCandidatesIn(scope) }.distinct()
        return candidates.filter { candidate ->
            ApiContextualAvailability.isAvailable(candidate, context) &&
                !candidate.isModuleApi &&
                !candidate.isInstanceApi &&
                // xmake runs a deprecated root API and asks the user to write `includes`
                // instead (`core/base/interpreter.lua`, `api_builtin_add_subdirs`); a call the
                // project already writes still resolves, the lookup does not offer it.
                !candidate.isDeprecatedRootApi
        }
    }

    private fun topLevelCandidatesIn(scope: ApiLookupView): List<ApiModel> =
        when (scope.domain) {
            // With a target's API in reach at the root, whose kind is `target`
            // (`core/project/project.lua`, `project.interpreter`).
            DomainKind.DESCRIPTION ->
                commonDescriptionCandidates(data) +
                    (if (scope.isNamespaceRoot) data.entriesByType[ApiType.DescriptionApi.NamespaceEnd].orEmpty() else emptyList()) +
                    scope.descriptionScopeType?.let { data.entriesByType[ApiType.DescriptionApi.ConfigurationItem(it)] }.orEmpty()

            DomainKind.CONFIGURATION -> {
                val currentConfigurationDomainType = scope.configurationType
                    ?.takeIf { it != ConfigurationDomainType.UNKNOWN }
                commonDescriptionCandidates(data) +
                    currentConfigurationDomainType?.let { configurationDomainType ->
                        configurationDomainEndCandidates(data, configurationDomainType) +
                            data.entriesByType[ApiType.DescriptionApi.ConfigurationItem(configurationDomainType)].orEmpty()
                    }.orEmpty()
            }

            DomainKind.SCRIPT -> scriptApis()

            DomainKind.UNKNOWN -> emptyList()
        }

    private fun commonDescriptionCandidates(data: ProjectApiModelIndexData): List<ApiModel> =
        data.entriesByType[ApiType.DescriptionApi.GlobalInterface].orEmpty() +
            data.configurationDomainEntries +
            data.entriesByType[ApiType.DescriptionApi.NamespaceEntry].orEmpty()

    private fun configurationDomainEndCandidates(
        data: ProjectApiModelIndexData,
        configurationDomainType: ConfigurationDomainType
    ): List<ApiModel> =
        data.entriesByType[ApiType.DescriptionApi.ConfigurationDomainEnd(configurationDomainType)].orEmpty()

    fun moduleFunctions(modulePath: ModulePath, context: ApiLookupView): List<ApiModel> {
        val candidates = data.moduleApisByPath[modulePath].orEmpty()
            .filterNot { it.type is ApiType.ScriptApi.CallableExtensionModule }
        return candidates.filter { ApiContextualAvailability.isAvailable(it, context) }
    }

    fun instanceApis(instanceType: InstanceType, context: ApiLookupView): List<ApiModel> {
        val apis = data.instanceApisByType[instanceType].orEmpty()
        return apis.filter { ApiContextualAvailability.isAvailable(it, context) }
    }

    fun instanceTypes(): Set<InstanceType> = data.instanceApisByType.keys

    fun findApiByQualifiedSelector(selector: QualifiedApiSelector, context: ApiLookupView): ApiModel? {
        return when (selector) {
            is QualifiedApiSelector.ModuleFunction -> moduleFunctions(selector.modulePath, context)
                .firstOrNull { it.name == selector.functionName }

            is QualifiedApiSelector.InstanceMethod -> instanceApis(selector.instanceType, context)
                .firstOrNull { it.name == selector.methodName }
        }
    }

    fun indexedModulePaths(): Set<ModulePath> = data.moduleApisByPath.keys

    fun extensionModulePaths(): Set<String> =
        data.extensionModulesByName.keys + data.callableExtensionModules

    fun descriptionBuiltinModulePaths(): Set<String> = data.descriptionBuiltinModulesByName.keys

    fun scriptBuiltinModulePaths(): Set<String> = data.scriptBuiltinModulesByName.keys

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
        return (data.extensionModulesByName[modulePath].orEmpty() + moduleApis)
            .distinctBy { it.fullName }
    }

    fun isExtensionModulePath(modulePath: String): Boolean =
        modulePath in data.extensionModulesByName || modulePath in data.callableExtensionModules

    fun isCallableExtensionModule(modulePath: String): Boolean =
        modulePath in data.callableExtensionModules

    fun configurationItems(configurationDomainType: ConfigurationDomainType): List<ApiModel> {
        if (configurationDomainType == ConfigurationDomainType.UNKNOWN) {
            return emptyList()
        }
        return data.entriesByType[ApiType.DescriptionApi.ConfigurationItem(configurationDomainType)] ?: emptyList()
    }

    companion object {
        private const val CORE_MODULE_PREFIX = "core."

        fun build(models: List<ApiModel>): ProjectApiModelIndex {
            val entries = models.toList()
            val data = ProjectApiModelIndexData(
                entries = entries,
                entriesByName = entries.groupBy { it.name },
                entriesByType = entries.groupBy { it.type },
                configurationDomainEntries = entries.filter { it.type is ApiType.DescriptionApi.ConfigurationDomainEntry },
                moduleApisByPath = entries.filter { it.isModuleApi }.groupBy { it.modulePath!! },
                instanceApisByType = entries.filter { it.isInstanceApi }.groupBy { it.instanceType!! },
                extensionModulesByName = entries.filter { it.type is ApiType.ScriptApi.ExtensionModuleApi }.groupBy { it.modulePath!!.value },
                callableExtensionModules = entries
                    .filter { it.type is ApiType.ScriptApi.CallableExtensionModule }
                    .mapNotNullTo(mutableSetOf()) { it.modulePath?.value },
                descriptionBuiltinModulesByName = entries.filter { it.type is ApiType.DescriptionApi.BuiltinModuleApi }.groupBy { it.modulePath!!.value },
                scriptBuiltinModulesByName = entries.filter {
                    it.type is ApiType.ScriptApi.BuiltinModuleApi && !it.modulePath!!.value.startsWith(CORE_MODULE_PREFIX)
                }.groupBy { it.modulePath!!.value }
            )
            return ProjectApiModelIndex(data)
        }
    }
}
