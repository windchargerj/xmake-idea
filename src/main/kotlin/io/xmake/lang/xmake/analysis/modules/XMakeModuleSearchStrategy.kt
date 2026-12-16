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

    fun resolve(moduleSubpath: String): ResolvedModuleFile? =
        ModuleFileFinder.resolve(searchRoots(), moduleSubpath, ModuleFileSource.XMAKE)

    // Probing directories touches disk. Cache the roots for the lifetime of each catalog snapshot.
    internal fun searchRoots(): List<ModuleSearchRoot> {
        val project = project ?: return XMakeModuleSearchEnvironment.environmentRoots
        project.getUserData(CATALOG_ROOTS)?.let { return it.value }
        val cached: CachedValue<List<ModuleSearchRoot>> = CachedValuesManager.getManager(project).createCachedValue(
            {
                val roots = XMakeModuleSearchEnvironment.installationFromCatalog(project)
                    ?.let(::rootsFrom)
                    ?: XMakeModuleSearchEnvironment.environmentRoots
                CachedValueProvider.Result.create(roots, project.xmakeApi.apiModificationTracker)
            },
            false,
        )
        project.putUserData(CATALOG_ROOTS, cached)
        return cached.value
    }

    private fun rootsFrom(installation: XMakeInstallLayoutFact): List<ModuleSearchRoot> {
        val coreImportDirectory = installation.programDirectory
            .childDirectory(XMakeModuleSearchEnvironment.CORE_IMPORT_RELATIVE_PATH)
        val programModulesDirectory = installation.programDirectory
            .childDirectory(XMakeModuleSearchEnvironment.MODULES_DIRECTORY_NAME)
        val globalModulesDirectory = installation.globalDirectory
            .childDirectory(XMakeModuleSearchEnvironment.MODULES_DIRECTORY_NAME)

        val listed = installation.moduleDirectories.filter(String::isNotBlank)
        val directories = listed.ifEmpty {
            listOfNotNull(globalModulesDirectory, programModulesDirectory, coreImportDirectory)
        }
        return buildList {
            val seen = mutableSetOf<String>()
            for (directory in directories) {
                val path = ModuleSearchFilesystemPaths.normalizePath(directory)
                if (!seen.add(pathKey(path))) continue
                val source = when {
                    samePath(path, coreImportDirectory) -> ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES
                    samePath(path, programModulesDirectory) -> ModuleSearchRootSource.XMAKE_MODULES
                    samePath(path, globalModulesDirectory) -> ModuleSearchRootSource.XMAKE_GLOBAL_MODULES
                    else -> ModuleSearchRootSource.XMAKE_ENV_MODULES
                }
                addLocalPathRoot(path, source)
            }
        }
    }

    private fun String.childDirectory(relativePath: String): String? {
        if (isBlank()) return null
        return ModuleSearchFilesystemPaths.pathOf(ModuleSearchFilesystemPaths.normalizePath(this), relativePath)
    }

    private fun pathKey(path: String): String =
        if (SystemInfo.isWindows) path.lowercase() else path

    private fun samePath(first: String, second: String?): Boolean =
        first.equals(second, ignoreCase = SystemInfo.isWindows)

    private companion object {
        val CATALOG_ROOTS = Key.create<CachedValue<List<ModuleSearchRoot>>>("xmake.module.search.roots.from.catalog")
    }
}
