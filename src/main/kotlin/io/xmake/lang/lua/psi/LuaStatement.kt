package io.xmake.lang.lua.psi

import com.intellij.lang.ASTNode
import org.antlr.intellij.adaptor.psi.ANTLRPsiNode

// (statement)
class LuaStatement(node: ASTNode) : ANTLRPsiNode(node) {

    /** The call this statement makes, `target("demo")`; null where the statement makes none. */
    val call: LuaFunctionCall?
        get() = children.filterIsInstance<LuaFunctionCall>().firstOrNull()
}
