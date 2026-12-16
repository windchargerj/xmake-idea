package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.definition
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

    private val bodies = mutableMapOf<LuaIdentifier, LuaFunctionBody>()
    private val localWrites = mutableMapOf<LuaStatement, MutableList<LocalWrite>>()

    init {
        PsiTreeUtil.processElements(psi) { element ->
            when (element) {
                is LuaFunctionBody -> element.definition()?.bareName?.let { bodies[it] = element }
                is LuaIdentifier -> if (LuaIdentifierRoles.isNameWrite(element)) indexLocalWrite(element)
                is LuaStatement -> ProgressManager.checkCanceled()
            }
            true
        }
    }

    operator fun get(write: LuaIdentifier): LuaFunctionBody? = bodies[write]

    fun localWritesOf(statement: LuaStatement): List<LocalWrite> = localWrites[statement].orEmpty()

    private fun indexLocalWrite(write: LuaIdentifier) {
        val binding = LuaNameVisibility.resolveBinding(write, environment = null) ?: return
        val statement = PsiTreeUtil.getParentOfType(write, LuaStatement::class.java) ?: return
        localWrites.getOrPut(statement) { mutableListOf() } += LocalWrite(binding, write)
    }
}
