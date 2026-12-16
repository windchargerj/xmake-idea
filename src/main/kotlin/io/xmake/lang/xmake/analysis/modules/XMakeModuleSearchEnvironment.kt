package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.XMakeInstallLayoutFact
import io.xmake.lang.xmake.language.xmakeCatalogSource
import java.io.File

internal sealed interface ModuleInstallation {
    data class Configured(val layout: XMakeInstallLayoutFact) : ModuleInstallation
    data object HostFallback : ModuleInstallation
    data object Unavailable : ModuleInstallation
}

/** Where xmake keeps its program and what belongs to no project, read as xmake itself reads
 *  them. The program directory is `os.programdir()`: `XMAKE_PROGRAM_DIR`, else the directory of
 *  the `xmake` the PATH names. The global one is `global.directory()` (`core/base/global.lua`). */
internal object XMakeModuleSearchEnvironment {

    private const val XMAKE_DIRECTORY_NAME = ".xmake"

    internal const val MODULES_DIRECTORY_NAME = "modules"

    internal const val CORE_IMPORT_RELATIVE_PATH = "core/sandbox/modules/import"

    private val isWindows = System.getProperty("os.name").contains("Windows", ignoreCase = true)

    private val hostProgramDirectory by lazy { programDirectory(System::getenv) }

    fun findXMakeDirectory(): String? = hostProgramDirectory

    /** The directories `import` searches in the environment of this process, found once:
     *  finding them walks the PATH and probes the directories. */
    val environmentRoots: List<ModuleSearchRoot> by lazy {
        environmentRoots(System::getenv, System.getProperty("user.home"))
    }

    /** The directories `import` searches in an environment, in the order xmake lists them in
     *  `module_directories`: the one `XMAKE_MODULES_DIR` names, the global ones, then the
     *  installation's and its core's. One that is not there is left out, and there is none where
     *  the environment names no xmake. */
    internal fun environmentRoots(env: (String) -> String?, home: String?): List<ModuleSearchRoot> = buildList {
        val xmakeDirectory = programDirectory(env) ?: return@buildList
        env("XMAKE_MODULES_DIR")
            ?.takeIf { it.isNotBlank() }
            ?.let(ModuleSearchFilesystemPaths::normalizePath)
            ?.let { addLocalPathRoot(it, ModuleSearchRootSource.XMAKE_ENV_MODULES) }
        hostGlobalDirectory(env, home)
            ?.let { ModuleSearchFilesystemPaths.pathOf(it, MODULES_DIRECTORY_NAME) }
            ?.let { addLocalPathRoot(it, ModuleSearchRootSource.XMAKE_GLOBAL_MODULES) }
        addLocalPathRoot(
            ModuleSearchFilesystemPaths.pathOf(xmakeDirectory, MODULES_DIRECTORY_NAME),
            ModuleSearchRootSource.XMAKE_MODULES,
        )
        addLocalPathRoot(
            ModuleSearchFilesystemPaths.pathOf(xmakeDirectory, CORE_IMPORT_RELATIVE_PATH),
            ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES,
        )
    }

    fun installation(project: Project): ModuleInstallation {
        if (project.isDisposed) return ModuleInstallation.Unavailable
        val source = project.xmakeCatalogSource
        val layout = (source.apiCatalog() as? CatalogSnapshot.Ready)?.value?.environment?.installation
        return installation(layout, source.allowHostFallback)
    }

    private fun installation(layout: XMakeInstallLayoutFact?, allowHostFallback: Boolean): ModuleInstallation =
        when {
            layout != null -> ModuleInstallation.Configured(layout)
            allowHostFallback -> ModuleInstallation.HostFallback
            else -> ModuleInstallation.Unavailable
        }

    fun programDirectory(project: Project): String? = installation(project).programDirectory()

    private fun ModuleInstallation.programDirectory(): String? = when (this) {
        is ModuleInstallation.Configured -> layout.programDirectory.normalizedPath()
        ModuleInstallation.HostFallback -> findXMakeDirectory()
        ModuleInstallation.Unavailable -> null
    }

    fun builtinIncludesDirectory(project: Project): String? {
        val installation = installation(project)
        if (installation is ModuleInstallation.Configured) {
            installation.layout.builtinIncludesDirectory.normalizedPath()?.let { return it }
        }
        return installation.programDirectory()?.let { ModuleSearchFilesystemPaths.pathOf(it, "includes") }
    }

    fun globalDirectory(project: Project): String? = installation(project).globalDirectory()

    private fun ModuleInstallation.globalDirectory(): String? = when (this) {
        is ModuleInstallation.Configured -> layout.globalDirectory.normalizedPath()
        ModuleInstallation.HostFallback -> hostGlobalDirectory(System::getenv, System.getProperty("user.home"))
            ?.normalizedPath()
        ModuleInstallation.Unavailable -> null
    }

    private fun hostGlobalDirectory(env: (String) -> String?, home: String?): String? =
        if (isWindows) windowsGlobalDirectory(env, home) else globalDirectory(env, home)

    private fun String.normalizedPath(): String? =
        takeIf { it.isNotBlank() }?.let(ModuleSearchFilesystemPaths::normalizePath)

    /** Whether a file is no project description: a file of the xmake installation, a file under
     *  one of its module directories, or a file under the global module directory. Under
     *  `modules`, which `import` searches, and `core`, which `require` reads, xmake runs every
     *  file as a script (`core/base/xmake.lua`, `modules/package/tools/xmake.lua`). Under
     *  `platforms` and `languages` it loads every file as one scope of its kind
     *  (`core/platform/platform.lua` line 465, `interp:make("platform")`), whole, with no
     *  `<kind>_end`. A file xmake itself reported among the project's description files is a
     *  description wherever it lies. */
    fun isOutsideDescriptions(project: Project, path: String): Boolean {
        if (project.isDisposed) return false
        val source = project.xmakeCatalogSource
        val environment = (source.apiCatalog() as? CatalogSnapshot.Ready)?.value?.environment
        val normalized = ModuleSearchFilesystemPaths.normalizePath(path)
        if (environment?.descriptionFiles.orEmpty().any { it.normalizedPath().equals(normalized, ignoreCase = isWindows) }) {
            return false
        }
        val installation = installation(environment?.installation, source.allowHostFallback)
        if (isUnderProgramDirectories(normalized, installation.programDirectory())) return true
        val globalModules = installation.globalDirectory()
            ?.let { ModuleSearchFilesystemPaths.pathOf(it, MODULES_DIRECTORY_NAME) }
        if (globalModules != null && isUnderDirectory(normalized, globalModules)) return true
        return environment?.installation?.moduleDirectories.orEmpty().any { directory ->
            directory.isNotBlank() && isUnderDirectory(normalized, ModuleSearchFilesystemPaths.normalizePath(directory))
        }
    }

    private fun isUnderProgramDirectories(normalizedPath: String, programDirectory: String?): Boolean =
        SCRIPT_AND_SCOPE_DIRECTORIES.any { name ->
            val directory = programDirectory?.let { ModuleSearchFilesystemPaths.pathOf(it, name) } ?: return@any false
            isUnderDirectory(normalizedPath, directory)
        }

    private fun isUnderDirectory(normalizedPath: String, normalizedDirectory: String): Boolean {
        val prefix = normalizedDirectory.trimEnd('/') + "/"
        return normalizedPath.startsWith(prefix, ignoreCase = isWindows)
    }

    internal fun isOutsideDescriptionsIgnoringCase(path: String, programDirectory: String?): Boolean {
        val directory = programDirectory ?: return false
        val normalized = ModuleSearchFilesystemPaths.normalizePath(path)
        return SCRIPT_AND_SCOPE_DIRECTORIES.any { name ->
            normalized.startsWith(ModuleSearchFilesystemPaths.pathOf(directory, name) + "/", ignoreCase = true)
        }
    }

    internal fun isOutsideDescriptionsMatchingCase(path: String, programDirectory: String?): Boolean {
        val directory = programDirectory ?: return false
        val normalized = ModuleSearchFilesystemPaths.normalizePath(path)
        return SCRIPT_AND_SCOPE_DIRECTORIES.any { name ->
            normalized.startsWith(ModuleSearchFilesystemPaths.pathOf(directory, name) + "/", ignoreCase = false)
        }
    }

    private val SCRIPT_AND_SCOPE_DIRECTORIES = listOf("modules", "core", "platforms", "languages")

    /** The first directory of the PATH that holds an `xmake`. */
    internal fun findXMakeInPath(env: (String) -> String?): String? {
        val pathEnv = env("PATH") ?: return null
        val pathSeparator = if (isWindows) ';' else ':'
        val xmakeName = if (isWindows) "xmake.exe" else "xmake"

        return pathEnv.split(pathSeparator).firstNotNullOfOrNull { dir ->
            val candidate = File(dir, xmakeName)
            if (candidate.exists()) ModuleSearchFilesystemPaths.normalizePath(dir) else null
        }
    }

    internal fun programDirectory(env: (String) -> String?): String? =
        env("XMAKE_PROGRAM_DIR")
            ?.takeIf { it.isNotBlank() }
            ?.let(ModuleSearchFilesystemPaths::normalizePath)
            ?: findXMakeInPath(env)

    /** `.xmake` under the directory `XMAKE_GLOBALDIR` names, else under the home directory
     *  (`core/base/global.lua`, `global.directory()`). */
    internal fun globalDirectory(env: (String) -> String?, home: String?): String? =
        namedGlobalDirectory(env) ?: homeDirectory(home)

    /** The same on Windows: `.xmake` under `%APPDATA%` while that directory exists, else under
     *  `%LOCALAPPDATA%`, else under the home directory. */
    internal fun windowsGlobalDirectory(env: (String) -> String?, home: String?): String? =
        namedGlobalDirectory(env) ?: appDataDirectory(env) ?: homeDirectory(home)

    private fun namedGlobalDirectory(env: (String) -> String?): String? =
        env("XMAKE_GLOBALDIR")
            ?.takeIf { it.isNotBlank() }
            ?.let { ModuleSearchFilesystemPaths.pathOf(it, XMAKE_DIRECTORY_NAME) }

    private fun appDataDirectory(env: (String) -> String?): String? =
        env("APPDATA")
            ?.takeIf { it.isNotBlank() }
            ?.let { ModuleSearchFilesystemPaths.pathOf(it, XMAKE_DIRECTORY_NAME) }
            ?.takeIf { File(it).isDirectory }
            ?: env("LOCALAPPDATA")
                ?.takeIf { it.isNotBlank() }
                ?.let { ModuleSearchFilesystemPaths.pathOf(it, XMAKE_DIRECTORY_NAME) }

    private fun homeDirectory(home: String?): String? =
        home
            ?.takeIf { it.isNotBlank() }
            ?.let { ModuleSearchFilesystemPaths.pathOf(it, XMAKE_DIRECTORY_NAME) }
}
