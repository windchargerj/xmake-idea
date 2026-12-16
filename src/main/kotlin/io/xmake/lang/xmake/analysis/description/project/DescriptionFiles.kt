package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME

/** Location of an `includes` call in the caller. */
internal class IncludeSite internal constructor(
    val caller: VirtualFile,
    val callStartOffset: Int,
    val callEndOffset: Int,
)

/** One file of a project's description: the root `xmake.lua`, or a file an `includes` reaches. */
internal class DescriptionSource internal constructor(
    /** The file as it is stored, which is what [psi] was parsed from. */
    val virtualFile: VirtualFile,
    /** The file as the IDE reads it: the PSI the editor holds for an `xmake.lua`, and a parse on
     *  demand for any other file. */
    val psi: PsiFile,
    /** Index in [DescriptionExecutionTrace.files]. Repeated loads have distinct
     *  [DescriptionLoadEvent.index] values but share this source. */
    val firstSeenIndex: Int,
    /** The first call that loads this file; null for the root. */
    val firstIncludeSite: IncludeSite?,
) {
    /** The static file view skips function bodies. Only the execution trace follows calls. */
    val topLevelGlobals: Map<String, PsiElement> by lazy { DescriptionGlobals.byName(psi) }

    val moduleDirectories: List<VirtualFile> by lazy { moduleDirectoriesOfFile() }

    private fun moduleDirectoriesOfFile(): List<VirtualFile> {
        val directory = virtualFile.parent ?: return emptyList()
        val added = mutableListOf<VirtualFile>()
        for (call in PsiTreeUtil.findChildrenOfType(psi, LuaFunctionCall::class.java)) {
            if (call.calleeName !in MODULE_DIRECTORY_CALLS) continue
            if (!call.isXMakeCallCandidate()) continue

            val toolchains = call.calleeName == "add_toolchaindirs"
            for (argument in call.arguments) {
                val path = LuaStaticStringLiterals.exactUnescapedStaticContentText(argument) ?: continue
                val named = directoryAt(directory, path) ?: continue
                if (toolchains) {
                    added += toolchainModuleDirectories(named)
                } else {
                    added += named
                }
            }
        }
        return added
    }

    private fun toolchainModuleDirectories(root: VirtualFile): List<VirtualFile> =
        root.children.mapNotNull { child ->
            if (!child.isValid || !child.isDirectory) return@mapNotNull null
            child.findChild(TOOLCHAIN_MODULES_DIRECTORY)?.takeIf { it.isDirectory }
        }

    /** Only literal paths relative to the declaring file can be resolved statically. */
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

/** Xmake resolves each include relative to its caller and shares globals across all loads. */
internal object DescriptionFiles {

    private val KEY = Key.create<CachedValue<DescriptionExecutionTrace>>("xmake.description.project")

    /** Xmake chooses the outermost ancestor containing xmake.lua (main._find_root). */
    fun rootDirectory(place: PsiElement): VirtualFile? {
        val directory = place.storedFileOrNull()?.virtualFile?.parent ?: return null
        return generateSequence(directory) { it.parent }
            .lastOrNull { it.findChild(XMAKE_LUA_FILE_NAME) != null }
    }

    /** The files of the description [place] is in, deduplicated in first-load order; the first is
     *  the root. */
    fun of(place: PsiElement): List<DescriptionSource> =
        executionTrace(place)?.files.orEmpty()

    /** Xmake searches the most recently added module directories first. */
    fun moduleDirectories(place: PsiElement): List<VirtualFile> =
        of(place).flatMap { it.moduleDirectories }.asReversed().distinct()

    /** The file that last wrote [name] before [place], excluding the current file. */
    fun globalSourceBefore(place: PsiElement, name: String): DescriptionSource? =
        activeGlobalDeclaration(place, name)?.file

    /** Only physical declarations can be navigation targets. */
    fun globalDeclarationBefore(place: PsiElement, name: String): PsiElement? =
        activeGlobalDeclaration(place, name)
            ?.declaration
            ?.identifier
            ?.takeIf { it.containingFile?.virtualFile != null }

    /** The same timeline as [globalDeclarationBefore], in completion order. */
    fun globalDeclarationsBefore(place: PsiElement): List<PsiElement> {
        val source = place.storedFileOrNull()?.virtualFile
        return executionTrace(place)?.globalDeclarationsBefore(source, place.textOffset)
            .orEmpty()
            .map { it.identifier }
            .filter { it.containingFile?.virtualFile != null }
    }

    /** The latest global declaration of [name] executed before [place], in a file other than the
     *  place's own file. */
    private fun activeGlobalDeclaration(
        place: PsiElement,
        name: String,
    ): ActiveGlobalDeclaration? {
        val trace = executionTrace(place) ?: return null
        val placeSource = place.storedFileOrNull()?.virtualFile
        return trace.activeGlobalDeclaration(placeSource, place.textOffset, name)
    }

    /** Queries from every included file share the root's cached trace. */
    internal fun executionTrace(place: PsiElement): DescriptionExecutionTrace? {
        val placeFile = place.storedFileOrNull() ?: return null
        if (placeFile.project.isDisposed) return null
        val cacheFile = cacheFileFor(placeFile)
        return CachedValuesManager.getCachedValue(cacheFile, KEY) {
            val rootSource = rootDirectory(cacheFile)?.findChild(XMAKE_LUA_FILE_NAME) ?: cacheFile.virtualFile
            val trace = rootSource?.let {
                traceDescription(placeFile.project, cacheFile, it)
            } ?: DescriptionExecutionTrace.EMPTY
            CachedValueProvider.Result.create(
                trace,
                PsiModificationTracker.MODIFICATION_COUNT,
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                placeFile.project.xmakeApi.apiModificationTracker,
            )
        }
    }

    /** The PSI that owns one description's shared cache. */
    private fun cacheFileFor(placeFile: PsiFile): PsiFile {
        val rootSource = rootDirectory(placeFile)?.findChild(XMAKE_LUA_FILE_NAME)
            ?: return placeFile
        if (rootSource == placeFile.virtualFile) return placeFile
        return PsiManager.getInstance(placeFile.project).findFile(rootSource)
            ?.takeIf { it.isValid }
            ?: placeFile
    }
}
