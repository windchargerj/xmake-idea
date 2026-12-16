package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.lang.xmake.script.modules.splitByLastDot

internal class ModuleExportResolver(
    project: Project,
    lookup: ProjectApiSemantics,
    scriptDirectory: VirtualFile?,
    moduleDirectories: Collection<VirtualFile> = emptyList(),
) {
    fun resolve(binding: ImportBinding): ModuleExports? =
        sources.firstNotNullOfOrNull { it.resolve(binding) }

    private val indexedExportsLookup = IndexedModuleExportsLookup(lookup::findIndexedModuleExports)
    private val luaModules = LuaModuleExports(project)
    private val moduleFileLookup = ImportedModuleFileLookup { binding ->
        ImportModuleFileResolver.resolveModuleFile(
            modulePath = binding.modulePath.value,
            search = LocalModuleSearch(
                scriptDirectory = scriptDirectory,
                rootDir = binding.rootDir,
                noLocal = binding.noLocal,
                moduleDirectories = moduleDirectories,
            ),
            project = project,
        )
    }

    // A path may identify a file, a member of its parent module, or a catalog entry.
    private val sources: List<ImportSource> = listOf(
        ModuleFileImport(
            moduleFileLookup = moduleFileLookup,
            luaModules = luaModules,
            indexedExportsLookup = indexedExportsLookup,
        ),
        ExportedMemberImport(
            moduleFileLookup = moduleFileLookup,
            indexedExportsLookup = indexedExportsLookup,
            luaModules = luaModules
        ),
        IndexedModuleImport(indexedExportsLookup)
    )
}

internal fun interface ImportSource {
    /** A null result leaves the next source free to resolve the same path. */
    fun resolve(binding: ImportBinding): ModuleExports?
}

internal class ModuleFileImport(
    private val moduleFileLookup: ImportedModuleFileLookup,
    private val luaModules: LuaModuleReader,
    private val indexedExportsLookup: IndexedModuleExportsLookup = IndexedModuleExportsLookup { null },
) : ImportSource {
    override fun resolve(binding: ImportBinding): ModuleExports? {
        val file = moduleFileLookup.resolveModuleFile(binding) ?: return null
        val key = binding.resolutionKeyFor(file)
        val path = binding.modulePath.value
        if (file.kind != ModuleFileKind.LUA_FILE) {
            return ModuleExports(
                modulePathText = path,
                resolutionKey = key,
                apis = emptyList(),
                kind = file.kind.toImportedObjectKind()
            )
        }

        val local = luaModules.extract(file, path)
        if (file.source == ModuleFileSource.LOCAL) return local.withResolutionKey(key)

        // For Xmake's own files prefer runtime APIs, but keep source declarations for navigation.
        val indexedApis = indexedExportsLookup.indexedExports(path)?.apis.orEmpty()
        return ModuleExports(
            modulePathText = path,
            resolutionKey = key,
            apis = indexedApis.ifEmpty { local.apis },
            memberDeclarations = local.memberDeclarations,
            kind = ImportedObjectKind.MODULE,
        )
    }
}

private fun ModuleFileKind.toImportedObjectKind(): ImportedObjectKind =
    when (this) {
        ModuleFileKind.LUA_FILE -> ImportedObjectKind.MODULE
        ModuleFileKind.LUA_DIRECTORY -> ImportedObjectKind.DIRECTORY
        ModuleFileKind.NATIVE_BINARY -> ImportedObjectKind.NATIVE_BINARY
        ModuleFileKind.NATIVE_SHARED -> ImportedObjectKind.NATIVE_SHARED
    }

/** When `a.b` has no module of its own, it can name the callable `b` exported by `a`. */
internal class ExportedMemberImport(
    private val moduleFileLookup: ImportedModuleFileLookup,
    private val indexedExportsLookup: IndexedModuleExportsLookup,
    private val luaModules: LuaModuleReader
) : ImportSource {
    override fun resolve(binding: ImportBinding): ModuleExports? {
        if (binding.inheritsApis) return null
        if (moduleFileLookup.resolveModuleFile(binding) != null) return null
        val path = binding.modulePath.value
        if (indexedExportsLookup.indexedExports(path) != null) return null

        val (parentPath, memberName) = path.splitByLastDot()
        if (parentPath == null) return null
        val parent = binding.copy(modulePath = ModulePath(parentPath))
        val file = moduleFileLookup.resolveModuleFile(parent) ?: return null
        if (file.kind != ModuleFileKind.LUA_FILE) return null

        val exports = luaModules.extract(file, parentPath)
        if (exports.memberDeclarations.none { it.name == memberName }) return null
        return ModuleExports(
            modulePathText = path,
            resolutionKey = binding.resolutionKeyFor(file, memberName),
            apis = emptyList(),
            kind = ImportedObjectKind.CALLABLE,
        )
    }
}

internal class IndexedModuleImport(
    private val indexedExportsLookup: IndexedModuleExportsLookup
) : ImportSource {
    override fun resolve(binding: ImportBinding): ModuleExports? =
        indexedExportsLookup.indexedExports(binding.modulePath.value)
            ?.withResolutionKey(binding.indexedResolutionKey())
}

internal fun interface IndexedModuleExportsLookup {
    fun indexedExports(modulePath: String): ModuleExports?
}

internal fun interface ImportedModuleFileLookup {
    fun resolveModuleFile(binding: ImportBinding): ResolvedModuleFile?
}

internal fun interface LuaModuleReader {
    fun extract(module: ResolvedModuleFile, modulePath: String): ModuleExports
}

internal fun ProjectApiSemantics.findIndexedModuleExports(modulePath: String): ModuleExports? {
    if (isCallableExtensionModule(modulePath)) {
        return ModuleExports(
            modulePathText = modulePath,
            apis = emptyList(),
            kind = ImportedObjectKind.CALLABLE
        )
    }
    val apis = importableModuleApis(modulePath)
    if (apis.isEmpty() && !hasExtensionModuleOrChildren(modulePath)) {
        return null
    }
    return ModuleExports(
        modulePathText = modulePath,
        apis = apis,
        kind = ImportedObjectKind.MODULE
    )
}

internal fun ModuleExports.withResolutionKey(resolutionKey: String): ModuleExports =
    copy(resolutionKey = resolutionKey)

internal fun ImportBinding.resolutionKeyFor(
    resolvedFile: ResolvedModuleFile,
    suffix: String? = null
): String = buildString {
    append("resolved|$modulePath|${resolvedFile.file.url}")
    append("|${resolvedFile.kind.name}|${resolvedFile.source.name}|${resolvedFile.searchRootSource.name}")
    append("|nolocal=$noLocal")
    if (suffix != null) append("|$suffix")
}

internal fun ImportBinding.indexedResolutionKey(): String =
    "indexed|$modulePath"
