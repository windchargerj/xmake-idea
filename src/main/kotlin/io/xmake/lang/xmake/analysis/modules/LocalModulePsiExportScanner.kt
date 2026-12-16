package io.xmake.lang.xmake.analysis.modules

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaWrites
import io.xmake.lang.lua.psi.LuaChunk

internal data class LuaExportDeclarations(
    val publicFunctionDeclarations: List<PsiModuleExport>,
    val tableMemberDeclarations: List<PsiModuleExport>,
)

internal object LocalModulePsiExportScanner {
    fun scan(file: PsiFile, sandboxBuiltinNames: Set<String>): LuaExportDeclarations? {
        if (PsiTreeUtil.findChildOfType(file, LuaChunk::class.java) == null) return null
        val writes = LuaWrites.forFile(file)
        val globals = writes.topLevelGlobals.associateBy { it.name }.values
            .filter { it.body != null && isPublicModuleFunctionName(it.name, sandboxBuiltinNames) }
            .map { PsiModuleExport.fromPsi(it.name, it.declarationElement) }
        return LuaExportDeclarations(globals, ReturnedModuleTable.members(file, writes))
    }
}

// The sandbox exports only newly introduced globals. Explicit return tables have their own keys.
internal fun isPublicModuleFunctionName(name: String, sandboxBuiltinNames: Set<String>): Boolean =
    isPublicMemberName(name) && name !in sandboxBuiltinNames

private val PUBLIC_MEMBER_NAME = Regex("""[A-Za-z][A-Za-z0-9_]*""")

internal fun isPublicMemberName(name: String): Boolean = PUBLIC_MEMBER_NAME.matches(name)
