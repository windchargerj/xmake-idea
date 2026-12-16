package io.xmake.lang.lua.analysis.calls

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaVariableDefinition
import io.xmake.lang.lua.psi.shape.LuaNamedFunction
import io.xmake.lang.lua.psi.shape.definition

internal class LuaFunctionDeclaration(
    val definition: LuaNamedFunction,
    val isTopLevelScope: Boolean,
    val isLocalFunction: Boolean,
) {
    val statement: LuaStatement get() = definition.statement
    val body: LuaFunctionBody get() = definition.body
    val declarationElement: LuaIdentifier get() = definition.path.last()
    val path: List<String> = definition.path.map { it.name }
    val name: String get() = path.last()
}

internal data class LuaFunctionDeclarationScan(
    val statements: List<LuaStatement>,
    val declarations: List<LuaFunctionDeclaration>
)

internal object LuaFunctionDeclarationScanner {

    private val SIMPLE_FUNCTION_NAME = Regex("""[A-Za-z_][A-Za-z0-9_]*""")

    fun isSimpleFunctionName(name: String): Boolean =
        SIMPLE_FUNCTION_NAME.matches(name)

    fun scan(root: PsiElement): LuaFunctionDeclarationScan? {
        val statements = mutableListOf<LuaStatement>()
        val declarations = mutableListOf<LuaFunctionDeclaration>()
        // Top-level writes see earlier chunk locals. Track them in source order so
        // checking each possible export never walks all preceding functions again.
        val chunkLocals = mutableSetOf<String>()
        var hasChunk = false
        PsiTreeUtil.processElements(root) { element ->
            when (element) {
                is LuaChunk -> hasChunk = true
                is LuaStatement -> {
                    ProgressManager.checkCanceled()
                    statements += element
                }
                is LuaAttributeNameList -> {
                    if ((element.parent as? LuaStatement)?.isTopLevel() == true) {
                        PsiTreeUtil.getChildrenOfTypeAsList(element, LuaIdentifier::class.java)
                            .mapTo(chunkLocals) { it.name }
                    }
                }
                is LuaFunctionBody -> {
                    if (element === root) return@processElements true
                    val function = element.definition() ?: return@processElements true
                    val topLevel = function.statement.isTopLevel()
                    if (!function.isScannedDeclaration(topLevel)) return@processElements true
                    val name = function.bareName?.name
                    val local = function.declaresLocal || (topLevel && name in chunkLocals)
                    if (topLevel && function.declaresLocal && name != null) chunkLocals += name
                    declarations += LuaFunctionDeclaration(function, topLevel, local)
                }
            }
            true
        }
        if (!hasChunk && statements.isEmpty()) return null
        return LuaFunctionDeclarationScan(statements, declarations)
    }

    private fun LuaStatement.isTopLevel(): Boolean =
        parent is LuaChunk || (parent is LuaBlock && parent.parent is LuaChunk)

    /** The scan indexes named declarations and top-level writes to a single bare name.
     *  A statement with multiple targets can define several independent functions. */
    private fun LuaNamedFunction.isScannedDeclaration(topLevel: Boolean): Boolean {
        if (body.parent === statement) return true
        if (!topLevel) return false
        val target = bareName?.parent as? LuaVariableDefinition ?: return false
        return PsiTreeUtil.getChildrenOfTypeAsList(target.parent, LuaVariableDefinition::class.java).size == 1
    }
}
