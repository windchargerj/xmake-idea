package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.grammar.LuaParser
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionDefinition
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaStatement
import org.antlr.intellij.adaptor.lexer.RuleIElementType

/** A named target and its own value. A write may change an earlier binding. */
internal class LuaNameWrite(
    val statement: LuaStatement,
    val path: List<LuaIdentifier>,
    val value: PsiElement?,
) {
    val declarationElement: LuaIdentifier get() = path.last()
    val name: String get() = declarationElement.name
    val bareName: LuaIdentifier? get() = path.singleOrNull()
    val body: LuaFunctionBody? = value?.directFunctionBody()

    val declaresLocal: Boolean
        get() = when (bareName?.parent) {
            is LuaStatement, is LuaAttributeNameList -> true
            else -> false
        }

    val isTopLevelScope: Boolean get() = statement.isAtChunkLevel()

    /** The lexical binding of the first name in the path. Null denotes the environment. */
    val rootBinding: LuaIdentifier? by lazy {
        val root = path.first()
        if (declaresLocal) root else LuaLexicalNameResolver.findVisibleLexicalDeclaration(root, root.name)
    }
}

internal fun PsiElement.isAtChunkLevel(): Boolean = parent is LuaChunk || (parent is LuaBlock && parent.parent is LuaChunk)

/** Direct declarations and assignments share the same target-to-value relation. */
internal fun LuaStatement.nameWrites(): List<LuaNameWrite> {
    val body = PsiTreeUtil.getChildOfType(this, LuaFunctionBody::class.java)
        ?: return LuaAssignmentInitializerShapes.writes(this)
    val path = when (val name = PsiTreeUtil.skipWhitespacesAndCommentsBackward(body)) {
        is LuaFunctionName -> {
            if (PsiTreeUtil.findChildOfType(name, PsiErrorElement::class.java) != null) return emptyList()
            PsiTreeUtil.getChildrenOfTypeAsList(name, LuaIdentifier::class.java)
        }
        is LuaIdentifier -> listOf(name) // local function f()
        else -> return emptyList()
    }
    if (path.isEmpty() || body.firstChild?.text != "(") return emptyList()
    return listOf(LuaNameWrite(this, path, body))
}

internal fun LuaFunctionBody.definition(): LuaNameWrite? {
    val statement = when (val owner = parent) {
        is LuaStatement -> owner
        else -> (literalExpression()?.parent as? LuaExpressionList)?.parent as? LuaStatement ?: return null
    }
    return statement.nameWrites().firstOrNull { it.body == this }
}

/** Only grouping parentheses preserve the literal. A call, index or operator changes the value. */
internal fun LuaFunctionBody.literalExpression(): LuaExpression? {
    val definition = parent as? LuaFunctionDefinition ?: return null
    var expression = definition.parent as? LuaExpression ?: return null
    while (expression.parent.isGrouping()) {
        expression = expression.parent.parent as? LuaExpression ?: return null
    }
    return expression
}

internal tailrec fun PsiElement.unparenthesized(): PsiElement {
    val prefix = firstChild ?: return this
    if (!prefix.isGrouping()) return this
    val inner = PsiTreeUtil.getChildOfType(prefix, LuaExpression::class.java) ?: return this
    return inner.unparenthesized()
}

private fun PsiElement.isGrouping(): Boolean =
    (node.elementType as? RuleIElementType)?.ruleIndex == LuaParser.RULE_prefixexp &&
        firstChild?.textMatches("(") == true && lastChild?.textMatches(")") == true

internal fun PsiElement.directFunctionBody(): LuaFunctionBody? {
    if (this is LuaFunctionBody) return this
    val expression = unparenthesized() as? LuaExpression ?: return null
    val literal = PsiTreeUtil.getChildOfType(expression, LuaFunctionDefinition::class.java) ?: return null
    return PsiTreeUtil.getChildOfType(literal, LuaFunctionBody::class.java)?.takeIf { it.firstChild?.text == "(" }
}
