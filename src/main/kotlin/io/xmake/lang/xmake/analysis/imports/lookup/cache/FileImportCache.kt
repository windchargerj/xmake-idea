package io.xmake.lang.xmake.analysis.imports.lookup.cache

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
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
import io.xmake.lang.xmake.analysis.imports.lookup.ImportScanRootKey
import io.xmake.lang.xmake.analysis.imports.lookup.ImportsInScope
import io.xmake.lang.xmake.analysis.imports.lookup.PsiImportScanRootQuery
import io.xmake.lang.xmake.analysis.imports.lookup.PsiScriptImportDeclarationCollector
import io.xmake.lang.xmake.analysis.imports.lookup.ResolvedImportBinding
import io.xmake.lang.xmake.analysis.imports.lookup.bindingsInScope
import io.xmake.lang.xmake.analysis.modules.ImportModuleFileResolver
import io.xmake.lang.xmake.analysis.modules.ModuleExportResolver
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.script.imports.PsiImport
import io.xmake.lang.xmake.analysis.script.imports.pointerToImportCall
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath
import java.util.concurrent.ConcurrentHashMap

/** Shares declarations and lazily resolved bindings across all use sites in one file. */
internal class FileImportCache private constructor(
    private val project: Project,
    private val file: XMakeFile,
    private val scriptImportsByRoot: Map<ImportScanRootKey, List<PsiImport>>,
    private val addImports: List<PsiImport>,
    private val exportResolver: ModuleExportResolver,
) {
    private val bindingsByDeclaration = ConcurrentHashMap<PsiImport, List<ResolvedImportBinding>>()

    fun importsAt(place: PsiElement? = null): ImportsInScope {
        val position = ImportLookupPosition(file, place)
        val candidates = declarationsAt(position).distinctBy(::identityOf)
        val visible = ImportDeclarationReachability.filter(candidates, position.useSite, position.offset)
        return ImportsInScope(project, visible, ::bindingsFor)
    }

    // Keep scan order across overlapping roots. add_imports follows all script bindings.
    private fun declarationsAt(position: ImportLookupPosition): List<PsiImport> = buildList {
        if (position.useSite == null || position.useSite is XMakeFile) {
            addAll(scriptImportsByRoot[position.scanRoot].orEmpty())
        } else {
            for ((root, imports) in scriptImportsByRoot) {
                if (root.contains(position.offset)) addAll(imports)
            }
        }
        addAll(addImports)
    }

    // A call can occur in both the file scan and a nested script scan.
    private fun identityOf(declaration: PsiImport) = DeclarationIdentity(
        className = declaration::class.qualifiedName.orEmpty(),
        modulePath = declaration.modulePath,
        startOffset = declaration.importCall?.textRange?.startOffset,
    )

    private data class DeclarationIdentity(
        val className: String,
        val modulePath: ModulePath,
        val startOffset: Int?,
    )

    internal fun resolvedBindingDeclarations(): Int = bindingsByDeclaration.size

    private fun bindingsFor(declarations: List<PsiImport>): List<ResolvedImportBinding> =
        declarations.flatMap { declaration ->
            bindingsByDeclaration.computeIfAbsent(declaration, ::resolveBindings)
        }

    private fun resolveBindings(declaration: PsiImport): List<ResolvedImportBinding> =
        declaration.bindingsInScope().mapNotNull { binding ->
            try {
                exportResolver.resolve(binding)?.let { exports ->
                    ResolvedImportBinding(binding, exports, declaration.pointerToImportCall)
                }
            } catch (e: ProcessCanceledException) {
                throw e
            } catch (e: RuntimeException) {
                LOG.warn("Resolving the exports of an import failed; the binding answers none", e)
                null
            }
        }

    companion object {
        private val LOG = logger<FileImportCache>()

        private val CACHE_KEY = Key.create<CachedValue<FileImportCache>>("xmake.import.lookup.cache")

        @RequiresReadLock
        fun forFile(file: XMakeFile): FileImportCache =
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

        private fun collectForFile(project: Project, file: XMakeFile, lookup: ProjectApiSemantics): FileImportCache {
            val roots = PsiImportScanRootQuery.scanEntries(file)
            val scriptImports = linkedMapOf<ImportScanRootKey, List<PsiImport>>()
            for ((root, element) in roots) {
                scriptImports.getOrPut(ImportScanRootKey.from(root)) {
                    PsiScriptImportDeclarationCollector.collect(element)
                }
            }
            val addImports = ImportDeclarationCollector.collectAddImportDeclarations(file) { fullName ->
                lookup.findByFullName(fullName) != null
            }
            return FileImportCache(
                project = project,
                file = file,
                scriptImportsByRoot = scriptImports,
                addImports = addImports,
                exportResolver = ModuleExportResolver(
                    project = project,
                    lookup = lookup,
                    scriptDirectory = roots.firstOrNull()
                        ?.let { (_, element) -> ImportModuleFileResolver.scriptDirectoryOf(element) },
                    moduleDirectories = DescriptionFiles.moduleDirectories(file),
                ),
            )
        }
    }
}
