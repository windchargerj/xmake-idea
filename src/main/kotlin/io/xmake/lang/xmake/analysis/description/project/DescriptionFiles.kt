package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeFileType

/** The `includes` call that loads a description file, and where it is written in its file. */
internal class DescriptionIncluder internal constructor(
    val file: VirtualFile,
    val callStartOffset: Int,
    val callEndOffset: Int,
)

/** One file of a project's description: the root `xmake.lua`, or a file an `includes` reaches. */
internal class DescriptionFile internal constructor(
    /** The file as it is stored, which is what [psi] was parsed from. */
    val source: VirtualFile,
    /** The file as the IDE reads it: the PSI the editor holds for an `xmake.lua`, and a parse on
     *  demand for any other file. */
    val psi: PsiFile,
    /** Where the file comes in xmake's load order, which runs each `includes` to the end before
     *  the next statement: a file of a lower order is loaded before one of a higher order. */
    val order: Int,
    /** The file whose `includes` loads this one; null for the root. */
    val includer: DescriptionIncluder?,
) {
    /** The names the file gives a global as it is loaded, `function helper()` or `helper = ...`,
     *  by name. A statement inside a function definition gives none: the function runs elsewhere,
     *  or later in a sandbox that sees nothing of the description. */
    val globals: Map<String, PsiElement> by lazy { globalsOf(psi) }

    /** The directories the file adds to the ones `import` searches. */
    val moduleDirectories: List<VirtualFile> by lazy { moduleDirectoriesOf(source, psi) }

    private fun globalsOf(psi: PsiFile): Map<String, PsiElement> =
        PsiTreeUtil.findChildrenOfType(psi, LuaStatement::class.java).asSequence()
            .filter { PsiTreeUtil.getParentOfType(it, LuaFunctionBody::class.java) == null }
            .mapNotNull(::globalOf)
            .sortedBy { it.textOffset }
            .distinctBy { it.text }
            .associate { it.text to it }

    /** The name a statement gives a global, when it gives one: `function name()` with one name,
     *  or an assignment to `name` that no local `name` of the file takes. */
    private fun globalOf(statement: LuaStatement): LuaIdentifier? {
        val first = LuaPsiVisibleLeaves.firstWithin(statement) ?: return null
        val name = when {
            first.text == "function" ->
                PsiTreeUtil.findChildOfType(statement, LuaFunctionName::class.java)
                    ?.let { PsiTreeUtil.findChildrenOfType(it, LuaIdentifier::class.java).singleOrNull() }

            first is LuaIdentifier && LuaIdentifierRoles.isAssignmentTarget(first) -> first
            else -> null
        } ?: return null
        return name.takeIf { LuaLexicalNameResolver.findVisibleLexicalDeclaration(it, it.text, it.textOffset) == null }
    }

    /** Each directory the file's `add_moduledirs` names, and the `modules` directory of each
     *  toolchain under one its `add_toolchaindirs` names. */
    private fun moduleDirectoriesOf(source: VirtualFile, psi: PsiFile): List<VirtualFile> {
        val directory = source.parent ?: return emptyList()
        val added = mutableListOf<VirtualFile>()
        PsiTreeUtil.findChildrenOfType(psi, LuaFunctionCall::class.java)
            .filter { it.calleeName in MODULE_DIRECTORY_CALLS && !PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(it) }
            .forEach { call ->
                val toolchains = call.calleeName == "add_toolchaindirs"
                call.arguments.mapNotNull(LuaStaticStringLiterals::exactUnescapedStaticContentText).forEach { path ->
                    val named = directoryAt(directory, path) ?: return@forEach
                    added += if (!toolchains) {
                        listOf(named)
                    } else {
                        named.children.filter { child ->
                            child.isValid && child.isDirectory &&
                                child.findChild(TOOLCHAIN_MODULES_DIRECTORY)?.isDirectory == true
                        }.map { child -> child.findChild(TOOLCHAIN_MODULES_DIRECTORY)!! }
                    }
                }
            }
        return added
    }

    /** xmake takes a directory that is not absolute as relative to the directory of the file that
     *  names it, after it replaces the `$(...)` in it; one with such a variable is not followed. */
    private fun directoryAt(directory: VirtualFile, path: String): VirtualFile? {
        if (VARIABLE_PREFIX in path || ':' in path || path.startsWith('/') || path.startsWith('\\')) return null
        return directory.findFileByRelativePath(path)?.takeIf { it.isValid && it.isDirectory }
    }

    private companion object {
        val MODULE_DIRECTORY_CALLS = setOf("add_moduledirs", "add_toolchaindirs")
        const val TOOLCHAIN_MODULES_DIRECTORY = "modules"
        const val VARIABLE_PREFIX = "$("
    }
}

/**
 * The files of a project's description, as xmake loads them.
 *
 * The root is the top-most directory holding an `xmake.lua` (`core/main.lua`, `main._find_root`).
 * From there every `includes` is followed to the files it names ([IncludeFilePattern]), each
 * relative to the directory of the file that writes it, an included file's own `includes`
 * included (`core/base/interpreter.lua`, `api_builtin_includes`). All description files share
 * one environment: a global one of them gives is there for the files loaded after it. A file the
 * walk reaches again is left out, where xmake would load it once more.
 */
internal object DescriptionFiles {

    private val KEY = Key.create<CachedValue<List<DescriptionFile>>>("xmake.description.files")
    private const val INCLUDE_FILE_SUFFIX = ".lua"

    /** The directory of the project's root `xmake.lua`: the top-most one holding it, from the
     *  directory of [place] up to the file system root. Null when none holds one. */
    fun rootDirectory(place: PsiElement): VirtualFile? {
        var directory = place.storedFileOrNull()?.virtualFile?.parent ?: return null
        var root: VirtualFile? = null
        while (true) {
            directory.findChild(XMAKE_LUA_FILE_NAME)?.let { root = directory }
            directory = directory.parent ?: return root
        }
    }

    /** The files of the description [place] is in, in xmake's load order; the first is the root. */
    fun of(place: PsiElement): List<DescriptionFile> {
        val file = place.storedFileOrNull() ?: return emptyList()
        if (file.project.isDisposed) return emptyList()
        return CachedValuesManager.getCachedValue(file, KEY) {
            CachedValueProvider.Result.create(
                walk(file),
                PsiModificationTracker.MODIFICATION_COUNT,
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                file.project.xmakeApi.apiModificationTracker,
            )
        }
    }

    /** The directories the description adds to the ones `import` searches, in the order xmake
     *  searches them: last added first (`core/sandbox/modules/import/core/sandbox/module.lua`,
     *  `add_directories`). A directory is the one each `add_moduledirs` names, and the `modules`
     *  directory of each toolchain under a directory `add_toolchaindirs` names
     *  (`core/project/project.lua`). */
    fun moduleDirectories(place: PsiElement): List<VirtualFile> =
        of(place).flatMap { it.moduleDirectories }.asReversed().distinct()

    /** The description file loaded before [place] that gives the global [name]. Null when none
     *  does, or when [place] is in the file that gives it, whose own statements Lua's scoping
     *  covers. */
    fun loadedGlobalBefore(place: PsiElement, name: String): DescriptionFile? {
        val files = of(place)
        val placeSource = place.storedFileOrNull()?.virtualFile
        val placeFile = files.firstOrNull { it.source == placeSource }
        val bySource = files.associateBy { it.source }
        return files.asSequence()
            .filter { it !== placeFile && it.globals.containsKey(name) }
            .firstOrNull { loadedBefore(it, name, bySource, placeFile, place.textOffset) }
    }

    /** The name where the declaration of the global [name] is written, in a file the IDE reads as
     *  xmake. Null when no description file loaded before [place] gives it, when it is in a file
     *  the IDE holds as no xmake file, or when [place] is in the file that gives it. */
    fun globalDeclarationBefore(place: PsiElement, name: String): PsiElement? =
        loadedGlobalBefore(place, name)?.globals?.get(name)?.takeIf { it.containingFile?.virtualFile != null }

    /** The walk depends on the file alone: the platform keeps the provider it was first given
     *  for a file, and runs it again for later callers. */
    private fun walk(placeFile: PsiFile): List<DescriptionFile> {
        val project = placeFile.project
        val files = mutableListOf<DescriptionFile>()
        val bySource = HashMap<VirtualFile, DescriptionFile>()

        fun visit(source: VirtualFile, includer: DescriptionIncluder?) {
            ProgressManager.checkCanceled()
            if (!source.isValid || bySource.containsKey(source)) return
            val psi = read(project, source, placeFile) ?: return
            val file = DescriptionFile(source, psi, files.size, includer)
            bySource[source] = file
            files += file
            PsiTreeUtil.findChildrenOfType(psi, LuaFunctionCall::class.java).forEach { call ->
                val loads = DescriptionIncludesLoads.of(call, source) ?: return@forEach
                loads.forEach { load ->
                    load.files.forEach { matched ->
                        visit(matched, DescriptionIncluder(source, call.textRange.startOffset, call.textRange.endOffset))
                    }
                }
            }
        }

        (rootDirectory(placeFile)?.findChild(XMAKE_LUA_FILE_NAME) ?: placeFile.virtualFile)?.let { visit(it, null) }
        return files
    }

    /** The file as the IDE reads it: the PSI of the file [placeFile] is in, the PSI the editor
     *  holds for any other `xmake.lua`, and a parse of the stored text for any other `.lua` file,
     *  which the IDE holds as no xmake file. */
    private fun read(project: Project, source: VirtualFile, placeFile: PsiFile): PsiFile? =
        when {
            source == placeFile.virtualFile -> placeFile
            !source.name.endsWith(INCLUDE_FILE_SUFFIX) -> null
            else -> PsiManager.getInstance(project).findFile(source) as? XMakeFile
                ?: PsiFileFactory.getInstance(project)
                    .createFileFromText(XMAKE_LUA_FILE_NAME, XMakeFileType.INSTANCE, VfsUtilCore.loadText(source))
        }

    /** Whether the global [name] of [file] is there when xmake reaches [offset] of [placeFile]. A
     *  file the place file includes is loaded by the end of that call. Any other file is loaded
     *  either before the place file begins, or only after it is done; one loaded before that is
     *  on the way to the place file gives only what stands before the `includes` leading there. */
    private fun loadedBefore(
        file: DescriptionFile,
        name: String,
        bySource: Map<VirtualFile, DescriptionFile>,
        placeFile: DescriptionFile?,
        offset: Int,
    ): Boolean {
        if (placeFile == null) return true
        var child = file
        while (true) {
            val includer = child.includer ?: break
            if (includer.file == placeFile.source) return includer.callEndOffset <= offset
            child = bySource[includer.file] ?: return false
        }
        if (file.order >= placeFile.order) return false
        var descendant: DescriptionFile = placeFile
        while (true) {
            val includer = descendant.includer ?: return true
            if (includer.file == file.source) {
                return file.globals.getValue(name).textRange.startOffset < includer.callStartOffset
            }
            descendant = bySource[includer.file] ?: return true
        }
    }

}
