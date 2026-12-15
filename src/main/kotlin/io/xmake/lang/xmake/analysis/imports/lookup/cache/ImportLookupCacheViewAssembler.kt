package io.xmake.lang.xmake.analysis.imports.lookup.cache

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.description.project.DescriptionFiles
import io.xmake.lang.xmake.analysis.imports.lookup.ImportDeclarationCollector
import io.xmake.lang.xmake.analysis.imports.lookup.ImportDeclarationReachability
import io.xmake.lang.xmake.analysis.imports.lookup.ImportLookupView
import io.xmake.lang.xmake.analysis.imports.lookup.ImportScanRootKey
import io.xmake.lang.xmake.analysis.imports.lookup.PsiImportScanRootQuery
import io.xmake.lang.xmake.analysis.imports.lookup.PsiScriptImportDeclarationCollector
import io.xmake.lang.xmake.analysis.imports.lookup.ResolvedImportBinding
import io.xmake.lang.xmake.analysis.imports.lookup.toImportBindings
import io.xmake.lang.xmake.analysis.modules.ImportModuleExportsResolver
import io.xmake.lang.xmake.analysis.modules.ImportModuleFileResolver
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.script.imports.PsiImport
import io.xmake.lang.xmake.analysis.script.imports.declarationElementPointer
import io.xmake.lang.xmake.language.XMakeFile
import java.util.concurrent.ConcurrentHashMap

/** The import lookup entry cached for one xmake.lua file: the declarations its scan roots and
 *  its `add_imports` collect, the bindings they resolve to, and the views a place in the file
 *  reads them through. The entry lives until the file, the project's PSI, the API catalog or
 *  the file system changes; so do the bindings, which depend on nothing else. */
internal class ImportLookupCacheViewAssembler private constructor(
    private val project: Project,
    private val file: XMakeFile,
    private val lookup: ProjectApiSemantics,
    private val data: ImportLookupCacheData,
) {
    private val moduleExportsResolver =
        ImportModuleExportsResolver(
            project = project,
            lookup = lookup,
            scriptDirectory = data.scriptDirectory,
            moduleDirectories = data.moduleDirectories
        )

    private val bindingsByDeclaration = ConcurrentHashMap<PsiImport, List<ResolvedImportBinding>>()

    /** How many import declarations of this file have their bindings resolved: one entry per
     *  declaration, however many places of the file read views through them. */
    internal fun resolvedBindingDeclarations(): Int = bindingsByDeclaration.size

    fun viewAt(place: PsiElement? = null): ImportLookupView {
        val mappedPlace = ImportLookupAnchorMapper.mapToFile(file, place)
        val anchor = mappedPlace?.let(ImportLookupAnchorMapper::anchor) ?: file
        val importScanRoot = PsiImportScanRootQuery.rootAt(anchor)
        val importScanRootKey = ImportScanRootKey.from(importScanRoot)
        val lookupOffset = mappedPlace?.textOffset
        return computeViewAt(
            importScanRootKey = importScanRootKey,
            place = mappedPlace,
            lookupOffset = lookupOffset ?: anchor.textOffset
        )
    }

    private fun computeViewAt(
        importScanRootKey: ImportScanRootKey,
        place: PsiElement?,
        lookupOffset: Int
    ): ImportLookupView {
        val moduleCollections = moduleCollectionsFor(importScanRootKey, place, lookupOffset)
        val declarations = (moduleCollections.flatten() + data.addImports)
            .distinctBy { declaration ->
                listOf(
                    declaration::class.qualifiedName.orEmpty(),
                    declaration.modulePath,
                    declaration.declarationElement?.textRange?.startOffset ?: -1
                )
            }
        val reachableDeclarations = ImportDeclarationReachability.filter(
            declarations = declarations,
            place = place,
            lookupOffset = lookupOffset
        )

        return ImportLookupView(
            project = project,
            declarations = reachableDeclarations,
            bindingsFor = ::bindingsFor,
        )
    }

    private fun bindingsFor(declarations: List<PsiImport>): List<ResolvedImportBinding> =
        declarations.flatMap { declaration ->
            bindingsByDeclaration.computeIfAbsent(declaration, ::resolveBindings)
        }

    private fun resolveBindings(declaration: PsiImport): List<ResolvedImportBinding> =
        declaration.toImportBindings().mapNotNull { binding ->
            try {
                moduleExportsResolver.resolve(binding)?.let { exports ->
                    ResolvedImportBinding(binding, exports, declaration.declarationElementPointer)
                }
            } catch (e: ProcessCanceledException) {
                throw e
            } catch (e: RuntimeException) {
                LOG.warn("Resolving the exports of an import failed; the binding answers none", e)
                null
            }
        }

    private fun moduleCollectionsFor(
        importScanRootKey: ImportScanRootKey,
        place: PsiElement?,
        lookupOffset: Int
    ): List<List<PsiImport>> {
        if (place == null || place is XMakeFile) {
            return listOf(data.moduleCollectionsByRoot[importScanRootKey] ?: emptyList())
        }
        return data.moduleCollectionsByRoot
            .filterKeys { key -> key.contains(lookupOffset) }
            .values
            .toList()
            .ifEmpty { listOf(emptyList()) }
    }

    private data class ImportLookupCacheData(
        val moduleCollectionsByRoot: Map<ImportScanRootKey, List<PsiImport>>,
        val addImports: List<PsiImport>,
        val scriptDirectory: VirtualFile?,
        val moduleDirectories: List<VirtualFile>,
    )

    companion object {
        private val LOG = logger<ImportLookupCacheViewAssembler>()

        private val CACHE_KEY = Key.create<CachedValue<ImportLookupCacheViewAssembler>>("xmake.import.lookup.cache")

        @RequiresReadLock
        fun forFile(file: XMakeFile): ImportLookupCacheViewAssembler =
            CachedValuesManager.getCachedValue(file, CACHE_KEY) {
                val project = file.project
                val lookup: ProjectApiSemantics = project.xmakeApi
                CachedValueProvider.Result.create(
                    collectForFile(project, file, lookup),
                    file,
                    PsiModificationTracker.MODIFICATION_COUNT,
                    lookup.apiModificationTracker,
                    VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS
                )
            }

        private fun collectForFile(project: Project, file: XMakeFile, lookup: ProjectApiSemantics): ImportLookupCacheViewAssembler {
            val importScanRoots = PsiImportScanRootQuery.scanEntries(file)
                .distinctBy { (root, _) -> ImportScanRootKey.from(root) }
            return ImportLookupCacheViewAssembler(
                project = project,
                file = file,
                lookup = lookup,
                data = ImportLookupCacheData(
                    moduleCollectionsByRoot = importScanRoots.associate { (root, element) ->
                        ImportScanRootKey.from(root) to PsiScriptImportDeclarationCollector.collect(element)
                    },
                    addImports = ImportDeclarationCollector.collectAddImportDeclarations(
                        anchor = file,
                        apiExists = { fullName -> lookup.findByFullName(fullName) != null }
                    ),
                    // Every scan root is a piece of the same file, so they share its directory.
                    scriptDirectory = importScanRoots.firstOrNull()
                        ?.let { (_, element) -> ImportModuleFileResolver.scriptDirectoryOf(element) },
                    moduleDirectories = DescriptionFiles.moduleDirectories(file),
                )
            )
        }
    }
}
