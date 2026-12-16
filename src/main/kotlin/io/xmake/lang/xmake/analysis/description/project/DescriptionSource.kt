package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiManager
import io.xmake.lang.lua.analysis.LuaWrites
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.shared.XMAKE_LUA_FILE_NAME

/** Repeated loads share a source. An on-demand parse has no virtual file of its own. */
internal class DescriptionSource private constructor(val virtualFile: VirtualFile, val psi: PsiFile) {
    val functions by lazy { DescriptionFunctions(psi) }

    companion object {
        /** Prefer editor PSI so unsaved changes participate in analysis. */
        fun read(source: VirtualFile, placeFile: PsiFile): DescriptionSource? {
            val project = placeFile.project
            val psi = when {
                source == placeFile.virtualFile -> placeFile
                !source.name.endsWith(".lua") -> return null
                else -> PsiManager.getInstance(project).findFile(source) as? XMakeFile
                    ?: PsiFileFactory.getInstance(project)
                        .createFileFromText(XMAKE_LUA_FILE_NAME, XMakeFileType, VfsUtilCore.loadText(source))
            }
            return DescriptionSource(source, psi)
        }
    }
}

/** Repeated loads share function bodies and the lexical targets of assignments. */
internal class DescriptionFunctions(psi: PsiFile) {
    class LocalWrite(val binding: LuaIdentifier, val write: LuaIdentifier)

    private val writes = LuaWrites.forFile(psi)

    operator fun get(write: LuaIdentifier): LuaFunctionBody? = writes[write]?.body

    fun localWritesOf(statement: LuaStatement): List<LocalWrite> =
        writes[statement].mapNotNull { write ->
            val target = write.bareName ?: return@mapNotNull null
            if (write.declaresLocal) return@mapNotNull null
            write.rootBinding?.let { LocalWrite(it, target) }
        }
}
