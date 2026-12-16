package io.xmake.lang.xmake.analysis.modules

import com.intellij.psi.PsiFile
import io.xmake.lang.lua.analysis.calls.LuaFunctionDeclarationScanner

internal data class LuaExportDeclarations(
    val publicFunctionDeclarations: List<PsiModuleExport>,
    val tableMemberDeclarations: List<PsiModuleExport>,
)

internal object LocalModulePsiExportScanner {
    fun scan(file: PsiFile, sandboxBuiltinNames: Set<String>): LuaExportDeclarations? {
        val scan = LuaFunctionDeclarationScanner.scan(file) ?: return null
        val globals = scan.topLevelGlobalWrites().associateBy { it.name }.values
            .filter { it.body != null && isPublicModuleFunctionName(it.name, sandboxBuiltinNames) }
            .map { PsiModuleExport.fromPsi(it.name, it.declarationElement) }
        return LuaExportDeclarations(globals, ReturnedModuleTable.members(file, scan))
    }
}

// The sandbox exports only newly introduced globals. Explicit return tables have their own keys.
internal fun isPublicModuleFunctionName(name: String, sandboxBuiltinNames: Set<String>): Boolean =
    isPublicMemberName(name) && name !in sandboxBuiltinNames

internal fun isPublicMemberName(name: String): Boolean =
    LuaFunctionDeclarationScanner.isSimpleFunctionName(name) && !name.startsWith("_")
