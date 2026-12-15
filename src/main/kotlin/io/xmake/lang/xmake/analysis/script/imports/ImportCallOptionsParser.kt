package io.xmake.lang.xmake.analysis.script.imports

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors

internal object ImportCallOptionsParser {

    fun parse(arg: PsiElement): ImportCallOptions {
        val table = LuaStaticTableConstructors.table(arg) ?: return ImportCallOptions()
        val fieldList = PsiTreeUtil.findChildOfType(table, LuaFieldList::class.java) ?: return ImportCallOptions()

        var alias: String? = null
        var anonymous = false
        var inherit = false
        var tryImport = false
        var noLocal = false
        var rootDir: String? = null

        for (child in fieldList.children) {
            val key = PsiTreeUtil.findChildOfType(child, LuaIdentifier::class.java) ?: continue
            val value = PsiTreeUtil.findChildOfType(child, LuaExpression::class.java) ?: continue

            when (key.text) {
                "alias" -> alias = extractStringValue(value)
                "anonymous" -> anonymous = extractBooleanValue(value)
                "inherit" -> inherit = extractBooleanValue(value)
                "try" -> tryImport = extractBooleanValue(value)
                "nolocal" -> noLocal = extractBooleanValue(value)
                "rootdir" -> rootDir = extractStringValue(value)
            }
        }

        return ImportCallOptions(
            alias = alias,
            anonymous = anonymous,
            inherit = inherit,
            tryImport = tryImport,
            noLocal = noLocal,
            rootDir = rootDir,
        )
    }

    private fun extractStringValue(expression: LuaExpression): String? =
        LuaStaticStringLiterals.contentText(expression)?.takeIf { it.isNotBlank() }

    private fun extractBooleanValue(expression: LuaExpression): Boolean =
        expression.text.trim() == "true"
}
