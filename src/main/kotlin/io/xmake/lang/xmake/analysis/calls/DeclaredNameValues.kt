package io.xmake.lang.xmake.analysis.calls

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.shape.LuaFirstIndexShape
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.lua.psi.shape.directFields
import io.xmake.lang.lua.psi.shape.directValue
import io.xmake.lang.lua.psi.shape.numericLiteral

/** Xmake removes a trailing dictionary as options, then joins the remaining values.
 * Only numeric fields enter the list of names, even in a table that also has keys. */
internal fun LuaArgs.declaredNameValues(): List<PsiElement> {
    val values = arguments
    val options = values.lastOrNull()?.let(LuaStaticTableConstructors::table)
        ?.takeIf { LuaStaticTableConstructors.firstIndexShape(it) == LuaFirstIndexShape.NIL }
    val keepTables = options?.disablesExpansion() == true
    return buildList {
        for (value in values) {
            val table = LuaStaticTableConstructors.table(value)
            if (table == null) {
                add(value)
                continue
            }
            if (table === options || keepTables) continue
            for (field in table.directFields()) {
                ProgressManager.checkCanceled()
                val first = field.firstChild ?: continue
                when {
                    first is LuaExpression -> add(first)
                    first.text == "[" && field.indexKey()?.numericLiteral() != null ->
                        add(field.lastChild as? LuaExpression ?: continue)
                }
            }
        }
    }
}

private fun LuaTableConstructor.disablesExpansion(): Boolean = directFields().any { field ->
    val value = field.lastChild as? LuaExpression ?: return@any false
    if (value.directValue().text != "false") return@any false
    when (field.firstChild?.text) {
        "expand" -> true
        "[" -> field.indexKey()?.let(LuaStaticStringLiterals::exactUnescapedStaticContentText) == "expand"
        else -> false
    }
}

private fun PsiElement.indexKey(): LuaExpression? =
    PsiTreeUtil.getChildOfType(this, LuaExpression::class.java)
