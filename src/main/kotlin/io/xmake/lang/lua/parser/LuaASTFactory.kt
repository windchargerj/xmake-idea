package io.xmake.lang.lua.parser

import com.intellij.lang.DefaultASTFactoryImpl
import com.intellij.psi.impl.source.tree.LeafElement
import com.intellij.psi.tree.IElementType
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStringLiteral
import org.antlr.intellij.adaptor.lexer.TokenIElementType

open class LuaASTFactory : DefaultASTFactoryImpl() {
    override fun createLeaf(type: IElementType, text: CharSequence): LeafElement {
        val tokenType = (type as? TokenIElementType)?.antlrTokenType ?: return super.createLeaf(type, text)
        return when (tokenType) {
            LuaLexer.NAME -> LuaIdentifier(type, text)
            in LUA_STRING_TOKENS -> LuaStringLiteral(type, text)
            else -> super.createLeaf(type, text)
        }
    }
}
