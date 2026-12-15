package io.xmake.lang.lua.editor.formatting

import com.intellij.formatting.IndentInfo
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import kotlin.math.max

/** How wide an indent of several levels is under indent options, and the text the formatter
 *  writes it with, for code that inserts text outside the formatter. */
internal object LuaIndentWidth {

    /** The columns [depth] levels of indent take; a level takes at least one column. */
    fun indentColumns(indentOptions: CommonCodeStyleSettings.IndentOptions?, depth: Int): Int =
        depth * max(indentOptions?.INDENT_SIZE ?: 4, 1)

    /** The text [depth] levels of indent are written with: what the formatter renders for
     *  [indentColumns], so completion writes the text reformat leaves. */
    fun indentString(indentOptions: CommonCodeStyleSettings.IndentOptions?, depth: Int): String {
        if (indentOptions == null || depth <= 0) return ""
        return IndentInfo(0, indentColumns(indentOptions, depth), 0).generateNewWhiteSpace(indentOptions)
    }
}
