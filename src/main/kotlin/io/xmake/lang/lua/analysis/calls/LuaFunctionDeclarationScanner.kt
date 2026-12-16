package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement

internal data class LuaFunctionDeclaration(
    val name: String,
    val path: List<String>,
    val isTopLevelScope: Boolean,
    val isLocalFunction: Boolean,
    val statement: LuaStatement,
    val declarationElement: PsiElement?
)

internal data class LuaFunctionDeclarationScan(
    val statements: List<LuaStatement>,
    val declarations: List<LuaFunctionDeclaration>
)

internal object LuaFunctionDeclarationScanner {

    private val SIMPLE_FUNCTION_NAME = Regex("""[A-Za-z_][A-Za-z0-9_]*""")

    fun isSimpleFunctionName(name: String): Boolean =
        SIMPLE_FUNCTION_NAME.matches(name)

    fun scan(root: PsiElement): LuaFunctionDeclarationScan? {
        val statements = PsiTreeUtil.findChildrenOfType(root, LuaStatement::class.java).toList()
        val hasLuaStructure = PsiTreeUtil.findChildOfType(root, LuaChunk::class.java) != null ||
            statements.isNotEmpty()
        if (!hasLuaStructure) {
            return null
        }
        return LuaFunctionDeclarationScan(
            statements = statements,
            declarations = statements.mapNotNull(::toFunctionDeclaration)
        )
    }

    private fun toFunctionDeclaration(statement: LuaStatement): LuaFunctionDeclaration? {
        val declarationScope = statement.parent
        val isTopLevelScope = declarationScope is LuaChunk ||
            (declarationScope is LuaBlock && declarationScope.parent is LuaChunk)
        val isLocalFunction = LuaIdentifierRoles.isLocalFunctionDeclaration(statement)
        val path = when {
            LuaIdentifierRoles.isFunctionDeclarationStatement(statement) -> functionPath(statement)
            isTopLevelScope && !isLocalFunction -> assignedFunctionName(statement)?.let(::listOf)
            else -> null
        } ?: return null
        return LuaFunctionDeclaration(
            name = path.last(),
            path = path,
            isTopLevelScope = isTopLevelScope,
            isLocalFunction = isLocalFunction,
            statement = statement,
            declarationElement = resolveDeclarationElement(statement, path.last())
        )
    }

    private fun resolveDeclarationElement(
        statement: LuaStatement,
        declaredName: String
    ): PsiElement? {
        val functionBody =
            PsiTreeUtil.findChildOfType(statement, LuaFunctionBody::class.java)
        val declarationEndOffset = functionBody?.textRange?.startOffset ?: statement.textRange.endOffset

        val functionName = PsiTreeUtil.findChildOfType(statement, LuaFunctionName::class.java)
        if (functionName != null) {
            return PsiTreeUtil.findChildrenOfType(functionName, LuaIdentifier::class.java)
                .filter { it.text == declaredName }
                .maxByOrNull { it.textOffset }
        }

        val identifiers = PsiTreeUtil.findChildrenOfType(statement, LuaIdentifier::class.java)
            .asSequence()
            .filter { it.text == declaredName }
            .filter { it.textOffset < declarationEndOffset }
            .sortedBy { it.textOffset }
            .toList()
        return identifiers.lastOrNull()
    }

    private fun functionPath(statement: LuaStatement): List<String>? {
        val keyword = LuaPsiVisibleLeaves.findWithin(statement, "function") ?: return null
        val path = mutableListOf<String>()
        var previous = keyword
        while (true) {
            val name = LuaPsiVisibleLeaves.nextWithin(previous, statement) ?: return null
            if (!isSimpleFunctionName(name.text)) return null
            path += name.text

            val separator = LuaPsiVisibleLeaves.nextWithin(name, statement) ?: return null
            when (separator.text) {
                "(" -> return path
                ".", ":" -> previous = separator
                else -> return null
            }
        }
    }

    private fun assignedFunctionName(statement: LuaStatement): String? {
        val name = LuaPsiVisibleLeaves.firstWithin(statement) ?: return null
        if (!isSimpleFunctionName(name.text)) return null

        val equals = LuaPsiVisibleLeaves.nextWithin(name, statement) ?: return null
        if (equals.text != "=") return null
        val keyword = LuaPsiVisibleLeaves.nextWithin(equals, statement) ?: return null
        if (keyword.text != "function") return null
        return name.text.takeIf { LuaPsiVisibleLeaves.nextWithin(keyword, statement)?.text == "(" }
    }
}
