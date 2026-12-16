package io.xmake.lang.xmake.analysis.inference.hooks

import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.isScriptRegistration
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.script.instances.InstanceType

internal object VerifiedHookReceiverTypeResolver {

    /** The receiver type of [hookName] for a callback whose scope kind is [scopeKind]. Direct
     *  hooks derive it from the call's context; scope-table hooks pass the entry's own type. */
    fun resolveReceiverType(
        scopeKind: ConfigurationScopeKind,
        hookName: String,
        api: XMakeProjectSemantics
    ): String? {
        val receiverType = when (scopeKind) {
            ConfigurationScopeKind.TARGET,
            ConfigurationScopeKind.OPTION,
            ConfigurationScopeKind.PACKAGE,
            ConfigurationScopeKind.TOOLCHAIN -> scopeKind.toDescriptionKeywordOrNull() ?: return null
            ConfigurationScopeKind.RULE,
            ConfigurationScopeKind.TASK,
            is ConfigurationScopeKind.Custom,
            ConfigurationScopeKind.UNKNOWN -> return null
        }
        if (InstanceType(receiverType) !in api.instanceTypes()) {
            return null
        }
        if (hookName !in verifiedPrimaryReceiverHookNames(api, scopeKind)) {
            return null
        }
        return receiverType
    }

    internal fun verifiedPrimaryReceiverHookFullNames(
        api: XMakeProjectSemantics,
        scopeKind: ConfigurationScopeKind
    ): Set<String> {
        val keyword = scopeKind.toDescriptionKeywordOrNull() ?: return emptySet()
        return verifiedPrimaryReceiverHookNames(api, scopeKind)
            .mapTo(linkedSetOf()) { hookName -> "$keyword.$hookName" }
    }

    internal fun currentHookApiFullNames(
        api: XMakeProjectSemantics,
        scopeKind: ConfigurationScopeKind
    ): Set<String> =
        currentHookApiItems(api, scopeKind)
            .mapTo(linkedSetOf()) { item -> item.fullName }

    private fun verifiedPrimaryReceiverHookNames(
        api: XMakeProjectSemantics,
        scopeKind: ConfigurationScopeKind
    ): Set<String> {
        val verified = VERIFIED_PRIMARY_RECEIVER_HOOK_NAMES_BY_SCOPE_KIND[scopeKind] ?: return emptySet()
        return currentHookApiItems(api, scopeKind)
            .mapTo(linkedSetOf()) { it.name }
            .intersect(verified)
    }

    private fun currentHookApiItems(
        api: XMakeProjectSemantics,
        scopeKind: ConfigurationScopeKind
    ): Set<ApiModel> {
        val keyword = scopeKind.toDescriptionKeywordOrNull() ?: return emptySet()
        return api.apiDeclarationModels()
            .asSequence()
            .filter { model -> model.type is ApiType.DescriptionApi.ConfigurationItem }
            .filter { model -> model.configurationScopeKind == scopeKind }
            .filter { model -> model.fullName == "$keyword.${model.name}" }
            .filter { model -> isScriptRegistration(model.name) }
            .toCollection(linkedSetOf())
    }

    // Catalog presence alone says nothing about the first parameter. Only hooks verified
    // against Xmake's docs or source qualify, excluding target.before_config and target.after_config.
    private val VERIFIED_PRIMARY_RECEIVER_HOOK_NAMES_BY_SCOPE_KIND = mapOf(
        ConfigurationScopeKind.OPTION to setOf(
            "after_check",
            "before_check",
            "on_check",
        ),
        ConfigurationScopeKind.PACKAGE to setOf(
            "on_check",
            "on_component",
            "on_download",
            "on_fetch",
            "on_install",
            "on_load",
            "on_source",
            "on_test",
        ),
        ConfigurationScopeKind.TARGET to setOf(
            "after_build",
            "after_build_file",
            "after_build_files",
            "after_buildcmd",
            "after_buildcmd_file",
            "after_buildcmd_files",
            "after_clean",
            "after_install",
            "after_installcmd",
            "after_link",
            "after_linkcmd",
            "after_load",
            "after_package",
            "after_prepare",
            "after_prepare_file",
            "after_prepare_files",
            "after_preparecmd",
            "after_preparecmd_file",
            "after_preparecmd_files",
            "after_run",
            "after_test",
            "after_uninstall",
            "after_uninstallcmd",
            "before_build",
            "before_build_file",
            "before_build_files",
            "before_buildcmd",
            "before_buildcmd_file",
            "before_buildcmd_files",
            "before_clean",
            "before_install",
            "before_installcmd",
            "before_link",
            "before_linkcmd",
            "before_package",
            "before_prepare",
            "before_prepare_file",
            "before_prepare_files",
            "before_preparecmd",
            "before_preparecmd_file",
            "before_preparecmd_files",
            "before_run",
            "before_test",
            "before_uninstall",
            "before_uninstallcmd",
            "on_build",
            "on_build_file",
            "on_build_files",
            "on_buildcmd",
            "on_buildcmd_file",
            "on_buildcmd_files",
            "on_clean",
            "on_config",
            "on_install",
            "on_installcmd",
            "on_link",
            "on_linkcmd",
            "on_load",
            "on_package",
            "on_prepare",
            "on_prepare_file",
            "on_prepare_files",
            "on_preparecmd",
            "on_preparecmd_file",
            "on_preparecmd_files",
            "on_run",
            "on_test",
            "on_uninstall",
            "on_uninstallcmd",
        ),
        ConfigurationScopeKind.TOOLCHAIN to setOf(
            "on_check",
            "on_load",
        ),
    )
}
