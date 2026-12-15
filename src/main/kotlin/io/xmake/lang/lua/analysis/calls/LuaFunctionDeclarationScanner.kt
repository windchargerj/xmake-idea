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
        val parsedName = when {
            LuaIdentifierRoles.isFunctionDeclarationStatement(statement) -> parseFunctionName(statement)
            isTopLevelScope && !isLocalFunction -> parseFunctionAssignmentName(statement)
            else -> null
        } ?: return null
        return LuaFunctionDeclaration(
            name = parsedName.path.last(),
            path = parsedName.path,
            isTopLevelScope = isTopLevelScope,
            isLocalFunction = isLocalFunction,
            statement = statement,
            declarationElement = resolveDeclarationElement(statement, parsedName.path.last())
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

    private fun parseFunctionName(statement: LuaStatement): ParsedFunctionName? {
        val tokens = statementTokens(statement)
        val functionIndex = tokens.indexOf("function")
        if (functionIndex < 0) return null

        val path = mutableListOf<String>()
        var index = functionIndex + 1
        var expectIdentifier = true

        while (index < tokens.size) {
            val token = tokens[index]
            if (token == "(") break
            if (expectIdentifier) {
                if (!isSimpleFunctionName(token)) return null
                path += token
                expectIdentifier = false
            } else {
                if (token != "." && token != ":") return null
                expectIdentifier = true
            }
            index++
        }

        if (path.isEmpty() || expectIdentifier) return null
        if (tokens.getOrNull(index) != "(") return null
        return ParsedFunctionName(path = path)
    }

    private fun statementTokens(statement: LuaStatement): List<String> = buildList {
        var leaf = LuaPsiVisibleLeaves.firstWithin(statement)
        while (leaf != null) {
            add(leaf.text)
            leaf = LuaPsiVisibleLeaves.nextWithin(leaf, statement)
        }
    }

    private fun parseFunctionAssignmentName(statement: LuaStatement): ParsedFunctionName? {
        val tokens = statementTokens(statement)
        if (tokens.size < 4 || tokens.getOrNull(1) != "=" || tokens.getOrNull(2) != "function") {
            return null
        }
        val name = tokens.first()
        if (!isSimpleFunctionName(name)) {
            return null
        }
        if (tokens.getOrNull(3) != "(") {
            return null
        }
        return ParsedFunctionName(path = listOf(name))
    }

    private data class ParsedFunctionName(
        val path: List<String>
    )
}
