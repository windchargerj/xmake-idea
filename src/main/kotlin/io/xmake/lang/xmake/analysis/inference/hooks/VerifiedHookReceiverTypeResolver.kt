package io.xmake.lang.xmake.analysis.inference.hooks

import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.isScriptRegistration
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.script.instances.InstanceType

internal object VerifiedHookReceiverTypeResolver {

    /** The scope comes from the enclosing description for direct calls and the entry for table hooks. */
    fun resolveReceiverType(
        scopeKind: ConfigurationScopeKind,
        hookName: String,
        api: ProjectApiCatalog
    ): String? {
        if (hookName !in verifiedReceiverHooksByScope[scopeKind].orEmpty()) return null
        if (!isScriptRegistration(hookName)) return null

        val receiverType = scopeKind.toDescriptionKeywordOrNull() ?: return null
        if (InstanceType(receiverType) !in api.instanceTypes()) return null

        val fullName = "$receiverType.$hookName"
        val registered = api.findByName(hookName).any { model ->
            model.type == ApiType.DescriptionApi.ConfigurationItem(scopeKind) && model.fullName == fullName
        }
        return if (registered) receiverType else null
    }

    // Only hooks whose first parameter is the scope instance according to Xmake's docs or source.
    // Registration alone is insufficient, as with target.before_config and target.after_config.
    private val verifiedReceiverHooksByScope = mapOf(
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
