package io.xmake.lang.xmake.ide.completion.lookup

import com.intellij.codeInsight.lookup.CharFilter
import com.intellij.codeInsight.lookup.Lookup
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntry
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import io.xmake.lang.xmake.language.XMakeLanguage

/** What typing does to the lookup while an xmake.lua completion is shown: `(`
 *  takes the API on offer and adds its parentheses, as it does in Kotlin and
 *  Java. A scope the user opens by hand (`target(`) is left to the default. */
class XMakeCompletionCharFilter : CharFilter() {

    override fun acceptChar(c: Char, prefixLength: Int, lookup: Lookup): Result? {
        if (c != '(' || lookup.psiFile?.language?.isKindOf(XMakeLanguage.INSTANCE) != true) return null
        val entry = lookup.currentItem?.`object` as? ApiCompletionEntry ?: return null
        return when (entry.insertKind) {
            ApiCompletionInsertKind.CALL_WITH_PARENTHESES,
            ApiCompletionInsertKind.CALLBACK_BLOCK,
            -> Result.SELECT_ITEM_AND_FINISH_LOOKUP

            ApiCompletionInsertKind.STRUCTURAL_ENTRY,
            ApiCompletionInsertKind.STRUCTURAL_END,
            -> null
        }
    }
}
