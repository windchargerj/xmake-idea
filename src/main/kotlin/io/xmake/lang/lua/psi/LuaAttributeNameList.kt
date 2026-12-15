package io.xmake.lang.lua.psi

import com.intellij.lang.ASTNode
import org.antlr.intellij.adaptor.psi.ANTLRPsiNode

// e.g., `a, b` in `local a, b`
class LuaAttributeNameList(node: ASTNode) : ANTLRPsiNode(node)
