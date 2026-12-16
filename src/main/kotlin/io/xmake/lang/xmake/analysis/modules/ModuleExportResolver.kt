package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.lang.xmake.script.modules.splitByLastDot

internal class ModuleExportResolver(
    private val findModuleFile: (ImportBinding) -> ResolvedModuleFile?,
    private val findIndexedExports: (String) -> ModuleExports?,
    private val luaModules: LuaModuleReader,
) {
    constructor(
        project: Project,
        lookup: ProjectApiCatalog,
        scriptDirectory: VirtualFile?,
        moduleDirectories: Collection<VirtualFile> = emptyList(),
    ) : this(
        findModuleFile = { binding ->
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
        },
        findIndexedExports = lookup::findIndexedModuleExports,
        luaModules = LuaModuleExports(project),
    )

    fun resolve(binding: ImportBinding): ModuleExports? {
        val file = findModuleFile(binding)
        if (file != null) return fileExports(binding, file)

        val path = binding.modulePath.value
        val indexed = findIndexedExports(path)
        if (indexed != null) return indexed.copy(resolutionKey = "indexed|$path")

        if (binding.inheritsApis) return null
        return resolveParentMember(binding)
    }

    private fun fileExports(binding: ImportBinding, file: ResolvedModuleFile): ModuleExports {
        val path = binding.modulePath.value
        val key = binding.fileResolutionKey(file)
        if (file.kind != ModuleFileKind.LUA_FILE) {
            return ModuleExports(
                modulePathText = path,
                resolutionKey = key,
                apis = emptyList(),
                kind = file.kind.toImportedObjectKind(),
                fileSource = file.source,
            )
        }

        val source = luaModules.extract(file, path)
        if (file.source == ModuleFileSource.LOCAL) return source.copy(resolutionKey = key, fileSource = file.source)

        // Xmake's runtime APIs take precedence, but navigation still needs the Lua declarations.
        val runtimeApis = findIndexedExports(path)?.apis.orEmpty()
        return source.copy(resolutionKey = key, fileSource = file.source, apis = runtimeApis.ifEmpty { source.apis })
    }

    /** An import of `a.b` can refer to a callable declared by the Lua module `a`. */
    fun resolveParentMember(binding: ImportBinding): ModuleExports? {
        val path = binding.modulePath.value
        val (parentPath, memberName) = path.splitByLastDot()
        if (parentPath == null) return null

        val parent = binding.copy(modulePath = ModulePath(parentPath))
        val file = findModuleFile(parent) ?: return null
        if (file.kind != ModuleFileKind.LUA_FILE) return null

        val exports = luaModules.extract(file, parentPath)
        if (exports.memberDeclarations.none { it.name == memberName }) return null
        return ModuleExports(
            modulePathText = path,
            resolutionKey = binding.fileResolutionKey(file, memberName),
            apis = emptyList(),
            kind = ImportedObjectKind.CALLABLE,
            fileSource = file.source,
        )
    }
}

private fun ImportBinding.fileResolutionKey(module: ResolvedModuleFile, memberName: String? = null): String =
    buildString {
        append("resolved|$modulePath|${module.file.url}")
        append("|${module.kind.name}|${module.source.name}|${module.searchRootSource.name}")
        append("|nolocal=$noLocal")
        if (memberName != null) append("|$memberName")
    }

private fun ModuleFileKind.toImportedObjectKind(): ImportedObjectKind =
    when (this) {
        ModuleFileKind.LUA_FILE -> ImportedObjectKind.MODULE
        ModuleFileKind.LUA_DIRECTORY -> ImportedObjectKind.DIRECTORY
        ModuleFileKind.NATIVE_BINARY -> ImportedObjectKind.NATIVE_BINARY
        ModuleFileKind.NATIVE_SHARED -> ImportedObjectKind.NATIVE_SHARED
    }

internal fun interface LuaModuleReader {
    fun extract(module: ResolvedModuleFile, modulePath: String): ModuleExports
}

internal fun ProjectApiCatalog.findIndexedModuleExports(modulePath: String): ModuleExports? {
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
