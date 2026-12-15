package io.xmake.lang.xmake.analysis.description.hooks

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * The module paths one `add_imports` argument names as written: a static string, or a table
 * whose positional entries are static strings. Invalid means this read found no non-blank
 * static module path, not that Xmake rejects the value at runtime.
 */
internal object PsiDescriptionAddImportsModulePathExtractor {

    fun extract(arg: PsiElement): List<Result> {
        val table = LuaStaticTableConstructors.table(arg)
        if (table != null) {
            return extractFromArray(table)
        }

        return listOf(extractModulePath(arg) ?: Result.Invalid(arg))
    }

    private fun extractFromArray(table: LuaTableConstructor): List<Result> {
        val fieldList = PsiTreeUtil.findChildOfType(table, LuaFieldList::class.java)
            ?: return listOf(Result.Invalid(table))

        val entries = fieldList.children.mapNotNull { field ->
            PsiTreeUtil.findChildOfType(field, LuaExpression::class.java)?.let { expression ->
                if ("=" in field.text) {
                    Result.Invalid(field)
                } else {
                    extractModulePath(expression) ?: Result.Invalid(field)
                }
            }
        }
        return entries.ifEmpty { listOf(Result.Invalid(table)) }
    }

    private fun extractModulePath(arg: PsiElement): Result.Valid? {
        val text = LuaStaticStringLiterals.contentText(arg) ?: return null
        if (text.isBlank()) {
            return null
        }
        return ModulePath(text).let(Result::Valid)
    }

    sealed interface Result {
        data class Valid(val modulePath: ModulePath) : Result
        data class Invalid(val element: PsiElement) : Result
    }
}
