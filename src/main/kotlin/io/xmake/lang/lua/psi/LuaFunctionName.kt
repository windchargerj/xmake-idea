package io.xmake.lang.lua.psi

import com.intellij.lang.ASTNode
import org.antlr.intellij.adaptor.psi.ANTLRPsiNode

// e.g., `T.foo` or `T:bar`
class LuaFunctionName(node: ASTNode) : ANTLRPsiNode(node)
