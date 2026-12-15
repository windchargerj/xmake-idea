package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.modules.path.splitByLastDot
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

internal class ImportModuleExportsResolver(
    project: Project,
    lookup: ProjectApiSemantics,
    scriptDirectory: VirtualFile?,
    moduleDirectories: Collection<VirtualFile> = emptyList(),
) {
    private val localExportsAssembler = LocalModuleExportsAssembler(project)

    private val indexedExportsLookup = IndexedModuleExportsLookup { modulePath ->
        lookup.findIndexedResolvedImportedModuleExports(modulePath)
    }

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

    private val localExportsExtraction = LocalModuleExportsExtraction { module, modulePath ->
        localExportsAssembler.extract(module, modulePath)
    }

    private val strategies: List<ImportModuleExportsStrategy> = listOf(
        ResolvedModuleFileExportsStrategy(
            moduleFileLookup = moduleFileLookup,
            localExportsExtraction = localExportsExtraction,
            indexedExportsLookup = indexedExportsLookup,
        ),
        InterfaceModuleExportsStrategy(
            moduleFileLookup = moduleFileLookup,
            indexedExportsLookup = indexedExportsLookup,
            localExportsExtraction = localExportsExtraction
        ),
        IndexedModuleExportsStrategy(indexedExportsLookup)
    )

    fun resolve(binding: ImportBinding): ResolvedImportedModuleExports? =
        strategies.firstNotNullOfOrNull { strategy -> strategy.resolve(binding) }
}

internal fun interface ImportModuleExportsStrategy {
    /** Returns only a positive static result; null does not prove absence. */
    fun resolve(binding: ImportBinding): ResolvedImportedModuleExports?
}

/** The path for a module file found on disk: a Lua file is read for its exports, xmake's own
 *  files prefer the catalog's runtime functions over local value assignments, and a file of
 *  another kind answers its kind alone. */
internal class ResolvedModuleFileExportsStrategy(
    private val moduleFileLookup: ImportedModuleFileLookup,
    private val localExportsExtraction: LocalModuleExportsExtraction,
    private val indexedExportsLookup: IndexedModuleExportsLookup = IndexedModuleExportsLookup { null },
) : ImportModuleExportsStrategy {
    override fun resolve(binding: ImportBinding): ResolvedImportedModuleExports? {
        val resolvedFile = moduleFileLookup.resolveModuleFile(binding) ?: return null
        val resolutionKey = binding.resolutionKeyFor(resolvedFile)
        val exports = if (resolvedFile.kind != ModuleFileKind.LUA_FILE) {
            ResolvedImportedModuleExports(
                identifier = binding.modulePath.value,
                resolutionKey = resolutionKey,
                apis = emptyList(),
                declarations = emptyList(),
                kind = resolvedFile.kind.toImportedObjectKind()
            )
        } else {
            val localExports = localExportsExtraction.extractLocalModuleExports(
                resolvedFile,
                binding.modulePath.value,
            )
            if (resolvedFile.source == ModuleFileSource.LOCAL) {
                localExports.withResolutionKey(resolutionKey)
            } else {
                ResolvedImportedModuleExports(
                    identifier = binding.modulePath.value,
                    resolutionKey = resolutionKey,
                    apis = mergeXmakeSourceApis(localExports.apis, binding.modulePath.value, indexedExportsLookup),
                    declarations = localExports.declarations,
                    kind = ImportedObjectKind.MODULE,
                )
            }
        }
        return exports
    }
}

private fun mergeXmakeSourceApis(
    localApis: List<ApiModel>,
    modulePath: String,
    indexedExportsLookup: IndexedModuleExportsLookup,
): List<ApiModel> {
    val indexedExports = indexedExportsLookup.indexedExports(modulePath) ?: return localApis
    return indexedExports.apis.ifEmpty { localApis }
}

private fun ModuleFileKind.toImportedObjectKind(): ImportedObjectKind =
    when (this) {
        ModuleFileKind.LUA_FILE -> ImportedObjectKind.MODULE
        ModuleFileKind.LUA_DIRECTORY -> ImportedObjectKind.DIRECTORY
        ModuleFileKind.NATIVE_BINARY -> ImportedObjectKind.NATIVE_BINARY
        ModuleFileKind.NATIVE_SHARED -> ImportedObjectKind.NATIVE_SHARED
    }

/** The path for a member of a module no file of its own answers: `a.b`, where `a` is a module
 *  whose file exports `b`, and the import returns just that callable. */
internal class InterfaceModuleExportsStrategy(
    private val moduleFileLookup: ImportedModuleFileLookup,
    private val indexedExportsLookup: IndexedModuleExportsLookup,
    private val localExportsExtraction: LocalModuleExportsExtraction
) : ImportModuleExportsStrategy {
    override fun resolve(binding: ImportBinding): ResolvedImportedModuleExports? {
        if (binding.inheritsApis) {
            return null
        }
        if (moduleFileLookup.resolveModuleFile(binding) != null ||
            indexedExportsLookup.indexedExports(binding.modulePath.value) != null
        ) {
            return null
        }
        val (parentModulePath, interfaceName) = binding.modulePath.value.splitByLastDot()
        val resolvedParentModulePath = parentModulePath ?: return null
        val resolvedParentFile = moduleFileLookup.resolveModuleFile(
            binding.copy(modulePath = ModulePath(resolvedParentModulePath))
        ) ?: return null
        if (resolvedParentFile.kind != ModuleFileKind.LUA_FILE) {
            return null
        }
        val parentExports = localExportsExtraction.extractLocalModuleExports(resolvedParentFile, resolvedParentModulePath)
        if (parentExports.declarations.none { it.name == interfaceName }) {
            return null
        }
        return ResolvedImportedModuleExports(
            identifier = binding.modulePath.value,
            resolutionKey = binding.resolutionKeyFor(resolvedParentFile, interfaceName),
            apis = emptyList(),
            kind = ImportedObjectKind.CALLABLE,
        )
    }
}

/** The path for a module with no file anywhere: the catalog indexes its apis. */
internal class IndexedModuleExportsStrategy(
    private val indexedExportsLookup: IndexedModuleExportsLookup
) : ImportModuleExportsStrategy {
    override fun resolve(binding: ImportBinding): ResolvedImportedModuleExports? =
        indexedExportsLookup.indexedExports(binding.modulePath.value)
            ?.withResolutionKey(binding.indexedResolutionKey())
}

internal fun interface IndexedModuleExportsLookup {
    fun indexedExports(modulePath: String): ResolvedImportedModuleExports?
}

internal fun interface ImportedModuleFileLookup {
    fun resolveModuleFile(binding: ImportBinding): ResolvedModuleFile?
}

internal fun interface LocalModuleExportsExtraction {
    fun extractLocalModuleExports(module: ResolvedModuleFile, modulePath: String): ResolvedImportedModuleExports
}

internal fun ProjectApiSemantics.findIndexedResolvedImportedModuleExports(modulePath: String): ResolvedImportedModuleExports? {
    if (isCallableExtensionModule(modulePath)) {
        return ResolvedImportedModuleExports(
            identifier = modulePath,
            apis = emptyList(),
            kind = ImportedObjectKind.CALLABLE
        )
    }
    val apis = importableModuleApis(modulePath)
    if (apis.isEmpty() && !hasExtensionModuleOrChildren(modulePath)) {
        return null
    }
    return ResolvedImportedModuleExports(
        identifier = modulePath,
        apis = apis,
        kind = ImportedObjectKind.MODULE
    )
}

internal fun ResolvedImportedModuleExports.withResolutionKey(resolutionKey: String): ResolvedImportedModuleExports =
    copy(resolutionKey = resolutionKey)

internal fun ImportBinding.resolutionKeyFor(
    resolvedFile: ResolvedModuleFile,
    suffix: String? = null
): String = buildString {
    append("resolved|")
    append(modulePath)
    append("|")
    append(resolvedFile.file.url)
    append("|")
    append(resolvedFile.kind.name)
    append("|")
    append(resolvedFile.source.name)
    append("|")
    append(resolvedFile.searchRootSource.name)
    append("|nolocal=")
    append(noLocal)
    if (suffix != null) {
        append("|")
        append(suffix)
    }
}

internal fun ImportBinding.indexedResolutionKey(): String =
    "indexed|$modulePath"
