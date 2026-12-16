package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaVariableDefinition
import io.xmake.lang.lua.psi.LuaVariableList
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
                is LuaFunctionBody -> functionNameOf(element)?.let { bodies[it] = element }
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

private fun functionNameOf(body: LuaFunctionBody): LuaIdentifier? {
    val statement = PsiTreeUtil.getParentOfType(body, LuaStatement::class.java) ?: return null
    if (body.parent === statement) {
        if (LuaIdentifierRoles.isLocalFunctionDeclaration(statement)) {
            return PsiTreeUtil.getChildrenOfTypeAsList(statement, LuaIdentifier::class.java).singleOrNull()
        }
        val name = PsiTreeUtil.getChildOfType(statement, LuaFunctionName::class.java) ?: return null
        return PsiTreeUtil.getChildrenOfTypeAsList(name, LuaIdentifier::class.java).singleOrNull()
    }

    // Only a direct initializer assigns the literal itself, not e.g. wrap(function() end).
    val values = PsiTreeUtil.getChildOfType(statement, LuaExpressionList::class.java) ?: return null
    val index = values.getExpressions().indexOfFirst { it.textRange == body.parent.textRange }
    if (index < 0) return null
    val locals = PsiTreeUtil.getChildOfType(statement, LuaAttributeNameList::class.java)
    if (locals != null) return PsiTreeUtil.getChildrenOfTypeAsList(locals, LuaIdentifier::class.java).getOrNull(index)
    val targets = PsiTreeUtil.getChildOfType(statement, LuaVariableList::class.java) ?: return null
    val target = targets.children.filterIsInstance<LuaVariableDefinition>().getOrNull(index) ?: return null
    return PsiTreeUtil.getChildrenOfTypeAsList(target, LuaIdentifier::class.java).singleOrNull()
        ?.takeIf(LuaIdentifierRoles::isAssignmentTarget)
}
