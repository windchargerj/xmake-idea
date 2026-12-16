package io.xmake.lang.xmake.analysis.calls

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.shape.LuaFirstIndexShape
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.lua.psi.shape.directFields
import io.xmake.lang.lua.psi.shape.directValue
import io.xmake.lang.lua.psi.shape.numericLiteral

/** Xmake takes a final table without index 1 as options. In the other tables,
 * table.join collects every numeric key, including indices after a gap. */
internal fun LuaArgs.declaredNameValues(): List<LuaString> {
    val values = arguments.map { it.directValue() }
    val options = (values.lastOrNull() as? LuaTableConstructor)
        ?.takeIf { LuaStaticTableConstructors.firstIndexShape(it) == LuaFirstIndexShape.NIL }
    val expand = options?.disablesExpansion() != true
    return buildList {
        for (value in values) {
            if (value is LuaString) add(value)
            if (!expand || value !is LuaTableConstructor || value === options) continue
            for (field in value.directFields()) {
                ProgressManager.checkCanceled()
                if (field.firstChild !is LuaExpression && field.indexKey()?.numericLiteral() == null) continue
                val expression = field.lastChild as? LuaExpression ?: continue
                val name = expression.directValue() as? LuaString ?: continue
                add(name)
            }
        }
    }
}

private fun LuaTableConstructor.disablesExpansion(): Boolean = directFields().any { field ->
    val value = field.lastChild as? LuaExpression ?: return@any false
    if (!value.directValue().textMatches("false")) return@any false
    field.firstChild?.textMatches("expand") == true ||
        field.indexKey()?.directValue()?.let(LuaStaticStringLiterals::exactUnescapedStaticContentText) == "expand"
}

private fun PsiElement.indexKey(): LuaExpression? {
    if (firstChild?.textMatches("[") != true) return null
    return PsiTreeUtil.getChildOfType(this, LuaExpression::class.java)
}
