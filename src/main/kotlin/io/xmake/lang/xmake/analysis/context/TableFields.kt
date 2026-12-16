package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.grammar.LuaParser
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaFunctionDefinition
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaTableConstructor
import org.antlr.intellij.adaptor.lexer.RuleIElementType

/** The keyed fields a table constructor writes, `{showmenu = true}`. The key, its `=` and its
 *  value are read as one shape, so callers never re-scan children for their text. */
@ConsistentCopyVisibility
data class TableFields private constructor(private val table: LuaTableConstructor) {

    sealed interface Slot {
        /** A key slot: the key being typed, or nothing yet between two fields. */
        data class Key(val typed: LuaIdentifier?) : Slot

        /** The value slot of a field. */
        data class Value(val field: PsiElement) : Slot
    }

    /** The table as an argument of the call behind [args], at [position] among that list's arguments. */
    data class Argument(val call: LuaFunctionCall, val args: LuaArgs, val position: Int)

    private data class KeyedField(
        val field: PsiElement,
        val key: LuaIdentifier,
        val equals: PsiElement,
        val value: PsiElement?,
    )

    private val keyedFieldShapes: List<KeyedField> =
        PsiTreeUtil.getChildOfType(table, LuaFieldList::class.java)
            ?.let(::directFields)
            .orEmpty()
            .mapNotNull(::keyedFieldOf)

    /** The keyed fields in their written order. */
    val keyedFields: List<PsiElement> get() = keyedFieldShapes.map(KeyedField::field)

    private val fields: List<PsiElement> get() = keyedFields

    fun keyOf(field: PsiElement): LuaIdentifier =
        keyedFieldShapes.singleOrNull { it.field === field }?.key
            ?: error("The field is not a keyed field of this table")

    fun isKey(identifier: LuaIdentifier): Boolean = keyedFieldShapes.any { it.key === identifier }

    /** Every key of the table but [key]. */
    fun keysExcept(key: LuaIdentifier?): Set<String> =
        keyedFieldShapes.map(KeyedField::key).filter { it !== key }.map { it.name }.toSet()

    /** The function body written as a field's whole value, `on_load = function ... end`. */
    fun directFunctionValue(field: PsiElement): LuaFunctionBody? {
        val value = keyedFieldShapes.singleOrNull { it.field === field }?.value ?: return null
        val definition = when (value) {
            is LuaFunctionDefinition -> value
            is LuaExpression -> PsiTreeUtil.findChildOfType(value, LuaFunctionDefinition::class.java)
                ?.takeIf { value.text.trim() == it.text }
            else -> null
        } ?: return null
        return PsiTreeUtil.getChildOfType(definition, LuaFunctionBody::class.java)
    }

    /** The slot the caret at [offset] is in: a key up to its `=` counts as its key slot. */
    fun slotAt(offset: Int): Slot {
        val field = keyedFieldShapes.firstOrNull { it.field.textRange.containsOffset(offset) }
            ?: return Slot.Key(null)
        val typed = field.key.takeIf { offset <= it.textRange.endOffset }
        return if (offset <= field.equals.textRange.startOffset) {
            Slot.Key(typed)
        } else {
            Slot.Value(field.field)
        }
    }

    /** In an unfinished dictionary, a bare key prefix still parses as a positional expression. */
    internal fun isEditingIncompleteKey(offset: Int): Boolean {
        if (slotAt(offset) !is Slot.Key) return false
        val list = PsiTreeUtil.getChildOfType(table, LuaFieldList::class.java) ?: return true
        val namedFields = keyedFields.toHashSet()
        return directFields(list).all { field ->
            if (field in namedFields) return@all true
            val key = LuaPsiVisibleLeaves.firstWithin(field) as? LuaIdentifier ?: return@all false
            field.text == key.text && offset in key.textRange.startOffset..key.textRange.endOffset
        }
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
        keyedFieldShapes.firstOrNull { PsiTreeUtil.isAncestor(it.field, element, false) }?.field

    private fun keyedFieldOf(field: PsiElement): KeyedField? {
        ProgressManager.checkCanceled()
        val key = LuaPsiVisibleLeaves.firstWithin(field) as? LuaIdentifier ?: return null
        val equals = LuaPsiVisibleLeaves.nextWithin(key, field)
            ?.takeIf { it.text == "=" }
            ?: return null
        val valueLeaf = LuaPsiVisibleLeaves.nextWithin(equals, field)
        val value = valueLeaf
            ?.let { PsiTreeUtil.getParentOfType(it, LuaExpression::class.java, false) }
            ?.takeIf { PsiTreeUtil.isAncestor(field, it, false) }
        return KeyedField(field, key, equals, value)
    }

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

        private fun directFields(fieldList: LuaFieldList): List<PsiElement> =
            fieldList.children.filter { child ->
                (child.node.elementType as? RuleIElementType)?.ruleIndex == LuaParser.RULE_field
            }
    }
}
