package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.location.storedFileOrNull

/** One file of a project's description: the root `xmake.lua`, or a file an `includes` reaches. */
internal class DescriptionSource(
    /** The file as it is stored, which is what [psi] was parsed from. */
    val virtualFile: VirtualFile,
    /** The file as the IDE reads it: the PSI the editor holds for an `xmake.lua`, and a parse on
     *  demand for any other file. */
    val psi: PsiFile,
) {
    /** The static file view skips function bodies. Only the execution trace follows calls. */
    val topLevelGlobals: Map<String, PsiElement> by lazy { DescriptionGlobals.byName(psi) }
}

/** Queries over the files and effects of a single description. */
internal object DescriptionFiles {

    fun rootDirectory(place: PsiElement): VirtualFile? = DescriptionProjects.rootDirectory(place)

    /** The files of the description [place] is in, deduplicated in first-load order; the first is
     *  the root. */
    fun of(place: PsiElement): List<DescriptionSource> =
        executionTrace(place)?.files.orEmpty()

    /** Xmake searches the most recently added module directories first. */
    fun moduleDirectories(place: PsiElement): List<VirtualFile> =
        executionTrace(place)?.moduleDirectories.orEmpty()

    fun globalSourceBefore(place: PsiElement, name: String): DescriptionSource? =
        executionTrace(place)?.globalWritesBefore(place.storedFileOrNull()?.virtualFile, place.textOffset)
            ?.firstOrNull { it.identifier.name == name }?.file

    fun globalDeclarationBefore(place: PsiElement, name: String): LuaIdentifier? =
        globalWritesBefore(place, place.textOffset).firstOrNull { it.name == name }

    fun globalDeclarationsBefore(place: PsiElement): List<LuaIdentifier> =
        globalWritesBefore(place, place.textOffset).distinctBy { it.name }.toList().asReversed()

    fun globalWritesBefore(place: PsiElement, offset: Int): Sequence<LuaIdentifier> {
        val trace = executionTrace(place) ?: return LuaNameVisibility.environmentWritesBefore(place, offset)
        val source = place.storedFileOrNull()?.virtualFile
        val writes = trace.globalWritesBefore(source, offset).map { it.identifier }
        if (trace.files.any { it.virtualFile == source }) return writes

        // A file outside the load graph has no project checkpoint for its own edits.
        return LuaNameVisibility.environmentWritesBefore(place, offset) + writes
    }

    fun executionTrace(place: PsiElement): DescriptionExecutionTrace? = DescriptionModel.forPlace(place)?.trace
}
