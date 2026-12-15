package io.xmake.lang.lua.editor.typing

import com.intellij.lang.BracePair
import com.intellij.lang.Language
import com.intellij.lang.PairedBraceMatcher
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType
import io.xmake.lang.lua.grammar.LuaLexer
import org.antlr.intellij.adaptor.lexer.PSIElementTypeFactory

class LuaBraceMatcher(language: Language) : PairedBraceMatcher {

    private val tokenTypes = PSIElementTypeFactory.getTokenIElementTypes(language)

    /** The brackets, then the keywords that open a block. A block closes with the `end` of
     *  whichever keyword opened it, and the `do` of a `for` or a `while` is the keyword at the
     *  opening of its body, so the `for` and the `while` are no braces of their own. */
    private val bracePairs = arrayOf(
        BracePair(tokenType(LuaLexer.OP), tokenType(LuaLexer.CP), false),
        BracePair(tokenType(LuaLexer.OB), tokenType(LuaLexer.CB), false),
        BracePair(tokenType(LuaLexer.OCU), tokenType(LuaLexer.CCU), true),
        BracePair(tokenType(LuaLexer.FUNCTION), tokenType(LuaLexer.END), true),
        BracePair(tokenType(LuaLexer.IF), tokenType(LuaLexer.END), true),
        BracePair(tokenType(LuaLexer.DO), tokenType(LuaLexer.END), true),
        BracePair(tokenType(LuaLexer.REPEAT), tokenType(LuaLexer.UNTIL), true),
    )

    override fun getPairs(): Array<BracePair> = bracePairs

    override fun isPairedBracesAllowedBeforeType(
        lbraceType: IElementType,
        contextType: IElementType?
    ): Boolean = true

    override fun getCodeConstructStart(file: PsiFile, openingBraceOffset: Int): Int =
        openingBraceOffset

    private fun tokenType(token: Int): IElementType = tokenTypes[token]
}
