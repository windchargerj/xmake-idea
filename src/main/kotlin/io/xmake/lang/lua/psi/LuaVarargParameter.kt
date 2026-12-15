package io.xmake.lang.lua.psi

import com.intellij.lang.ASTNode
import org.antlr.intellij.adaptor.psi.ANTLRPsiNode

// e.g., `...`, `...args`
class LuaVarargParameter(node: ASTNode) : ANTLRPsiNode(node)
