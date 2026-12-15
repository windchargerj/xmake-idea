package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaTableConstructor

/** The fields a table constructor writes as `key = value`, `{showmenu = true}`. */
data class TableFields private constructor(private val table: LuaTableConstructor) {

    sealed interface Slot {
        /** A key slot: the key being typed, or nothing yet between two fields. */
        data class Key(val typed: LuaIdentifier?) : Slot

        /** The value slot of a field. */
        data class Value(val field: PsiElement) : Slot
    }

    /** The table as an argument of the call behind [args], at [position] among that list's arguments. */
    data class Argument(val call: LuaFunctionCall, val args: LuaArgs, val position: Int)

    /** The fields in order. */
    val keyedFields: List<PsiElement> =
        PsiTreeUtil.getChildOfType(table, LuaFieldList::class.java)?.children
            ?.filter { field -> field.firstChild is LuaIdentifier && field.children.any { it.text == "=" } }
            .orEmpty()

    fun keyOf(field: PsiElement): LuaIdentifier = field.firstChild as LuaIdentifier

    fun isKey(identifier: LuaIdentifier): Boolean = keyedFields.any { keyOf(it) === identifier }

    /** Every key of the table but [key]. */
    fun keysExcept(key: LuaIdentifier?): Set<String> =
        keyedFields.map(::keyOf).filter { it !== key }.map { it.name }.toSet()

    /** The slot the caret at [offset] is in: a key up to its `=` counts as its key slot. */
    fun slotAt(offset: Int): Slot {
        val field = keyedFields.firstOrNull { it.textRange.containsOffset(offset) } ?: return Slot.Key(null)
        val typed = keyOf(field).takeIf { offset <= it.textRange.endOffset }
        val equals = field.children.firstOrNull { it.text == "=" }
        return if (equals == null || offset <= equals.textRange.startOffset) Slot.Key(typed) else Slot.Value(field)
    }

    /** The call the table is an argument of; null when the table is a value nested in an argument.
     *  The argument list holding the table is the anchor: a call the user has not closed yet can
     *  make the parser hang it on an enclosing call instead of on the one being typed. */
    fun callArgument(): Argument? {
        val argument = table.parent as? LuaExpression ?: return null
        if (argument.text != table.text) return null
        val args = PsiTreeUtil.getParentOfType(argument, LuaArgs::class.java, false) ?: return null
        val call = args.parent as? LuaFunctionCall ?: return null
        val position = args.arguments.indexOfFirst { it === argument }
        return Argument(call, args, position).takeIf { position >= 0 }
    }

    /** The field [element] is in, when it is the key, the `=` or the value of one. */
    fun holding(element: PsiElement): PsiElement? =
        keyedFields.firstOrNull { PsiTreeUtil.isAncestor(it, element, false) }

    companion object {
        /** The fields of the table [element] is written in. */
        fun around(element: PsiElement): TableFields? =
            PsiTreeUtil.getParentOfType(element, LuaTableConstructor::class.java, false)?.let(::TableFields)

        /** The field of a table around [element] that holds it, through nested tables: the key,
         *  the `=` or the value of a field belongs to that field; the array part of a table to none. */
        fun fieldAround(element: PsiElement): PsiElement? {
            var table = PsiTreeUtil.getParentOfType(element, LuaTableConstructor::class.java, false)
            while (table != null) {
                TableFields(table).holding(element)?.let { return it }
                table = PsiTreeUtil.getParentOfType(table, LuaTableConstructor::class.java)
            }
            return null
        }
    }
}
