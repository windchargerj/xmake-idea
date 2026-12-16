package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.grammar.LuaParser
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionDefinition
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import org.antlr.intellij.adaptor.lexer.RuleIElementType

/** The syntax giving a function its name. A write can refer to an earlier lexical declaration. */
internal class LuaNamedFunction(
    val statement: LuaStatement,
    val body: LuaFunctionBody,
    val path: List<LuaIdentifier>,
) {
    /** The declaration or write itself. A member such as `t:run` has no bare name. */
    val bareName: LuaIdentifier? get() = path.singleOrNull()

    /** Only a local declaration introduces a new binding, even when a write targets a local. */
    val declaresLocal: Boolean
        get() = when (bareName?.parent) {
            is LuaStatement, is LuaAttributeNameList -> true
            else -> false
        }
}

/** Only the function value itself can be named by its assignment slot. */
internal fun LuaFunctionBody.definition(): LuaNamedFunction? {
    if (firstChild?.text != "(") return null
    val owner = parent
    if (owner is LuaStatement) {
        val path = when (val name = PsiTreeUtil.skipWhitespacesAndCommentsBackward(this)) {
            is LuaFunctionName -> {
                if (PsiTreeUtil.findChildOfType(name, PsiErrorElement::class.java) != null) return null
                PsiTreeUtil.getChildrenOfTypeAsList(name, LuaIdentifier::class.java)
            }
            is LuaIdentifier -> listOf(name) // local function f()
            else -> return null
        }
        if (path.isEmpty()) return null
        return LuaNamedFunction(owner, this, path)
    }

    val value = literalExpression() ?: return null
    val values = value.parent as? LuaExpressionList ?: return null
    val statement = values.parent as? LuaStatement ?: return null
    val index = values.getExpressions().indexOf(value)
    val name = LuaAssignmentInitializerShapes.targets(values).getOrNull(index) ?: return null
    return LuaNamedFunction(statement, this, listOf(name))
}

/** Grouping parentheses preserve a literal. Indexing, calling or combining it creates another expression. */
internal fun LuaFunctionBody.literalExpression(): LuaExpression? {
    val definition = parent as? LuaFunctionDefinition ?: return null
    var expression = definition.parent as? LuaExpression ?: return null
    while ((expression.parent.node.elementType as? RuleIElementType)?.ruleIndex == LuaParser.RULE_prefixexp) {
        val group = expression.parent
        if (group.firstChild?.text != "(" || group.lastChild?.text != ")") return null
        expression = group.parent as? LuaExpression ?: return null
    }
    return expression
}
