package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.SystemInfo
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.api.XMakeInstallLayoutFact

internal class XMakeModuleSearchStrategy(
    private val project: Project? = null,
) {

    fun resolve(moduleSubpath: String): ResolvedModuleFile? {
        searchRoots().forEach { root ->
            val candidate = ModuleFileFinder.findModule(root, moduleSubpath)
            if (candidate != null) {
                return ResolvedModuleFile(candidate.file, candidate.kind, ModuleFileSource.XMAKE, root.source)
            }
        }
        return null
    }

    /** Finding a root reads the disk, so the catalog's roots are found once per state of the
     *  catalog, as the environment's are once per process. */
    internal fun searchRoots(): List<ModuleSearchRoot> {
        val project = project ?: return XMakeModuleSearchEnvironment.environmentRoots
        val cached = project.getUserData(CATALOG_ROOTS)
            ?: CachedValuesManager.getManager(project)
                .createCachedValue(
                    {
                        CachedValueProvider.Result.create(
                            XMakeModuleSearchEnvironment.installationFromCatalog(project)
                                ?.let(::rootsFrom)
                                ?: XMakeModuleSearchEnvironment.environmentRoots,
                            project.xmakeApi.apiModificationTracker,
                        )
                    },
                    false,
                )
                .also { project.putUserData(CATALOG_ROOTS, it) }
        return cached.value
    }

    private fun rootsFrom(installation: XMakeInstallLayoutFact): List<ModuleSearchRoot> {
        val programDirectory = installation.programDirectory
            .takeIf { it.isNotBlank() }
            ?.let(ModuleSearchFilesystemPaths::normalizePath)
        val globalDirectory = installation.globalDirectory
            .takeIf { it.isNotBlank() }
            ?.let(ModuleSearchFilesystemPaths::normalizePath)
        val coreImportDirectory = programDirectory?.let {
            ModuleSearchFilesystemPaths.pathOf(it, XMakeModuleSearchEnvironment.CORE_IMPORT_RELATIVE_PATH)
        }
        val programModulesDirectory = programDirectory?.let {
            ModuleSearchFilesystemPaths.pathOf(it, XMakeModuleSearchEnvironment.MODULES_DIRECTORY_NAME)
        }
        val globalModulesDirectory = globalDirectory?.let {
            ModuleSearchFilesystemPaths.pathOf(it, XMakeModuleSearchEnvironment.MODULES_DIRECTORY_NAME)
        }

        val listed = installation.moduleDirectories.filter(String::isNotBlank)
        val directories = listed.ifEmpty {
            listOfNotNull(globalModulesDirectory, programModulesDirectory, coreImportDirectory)
        }
        val seen = HashSet<String>()
        return buildList {
            directories.forEach { directory ->
                val normalized = ModuleSearchFilesystemPaths.normalizePath(directory)
                if (!seen.add(pathKey(normalized))) return@forEach
                val source = when {
                    coreImportDirectory != null && samePath(normalized, coreImportDirectory) ->
                        ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES
                    programModulesDirectory != null && samePath(normalized, programModulesDirectory) ->
                        ModuleSearchRootSource.XMAKE_MODULES
                    globalModulesDirectory != null && samePath(normalized, globalModulesDirectory) ->
                        ModuleSearchRootSource.XMAKE_GLOBAL_MODULES
                    else -> ModuleSearchRootSource.XMAKE_ENV_MODULES
                }
                addLocalPathRoot(normalized, source)
            }
        }
    }

    private fun pathKey(path: String): String =
        if (SystemInfo.isWindows) path.lowercase() else path

    private fun samePath(first: String, second: String): Boolean =
        first.equals(second, ignoreCase = SystemInfo.isWindows)

    private companion object {
        val CATALOG_ROOTS = Key.create<CachedValue<List<ModuleSearchRoot>>>("xmake.module.search.roots.from.catalog")
    }
}
