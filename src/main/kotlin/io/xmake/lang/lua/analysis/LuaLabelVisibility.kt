package io.xmake.lang.lua.analysis

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaLexicalNameResolver

internal object LuaLabelVisibility {

    /** Labels visible from [place]: the labels declared directly in each scope of the label
     *  scope chain, in block order. Labels inside nested blocks or local functions are not in
     *  scope from outside and are not offered. */
    fun visibleLabelNames(place: PsiElement): List<String> {
        val seen = linkedSetOf<String>()
        for (scope in labelScopeChain(place)) {
            labelsDeclaredInScope(scope).forEach { seen.add(it.text) }
        }
        return seen.toList()
    }

    fun resolveLabelReference(element: LuaIdentifier): LuaIdentifier? {
        if (!LuaIdentifierRoles.isGotoLabelReference(element)) {
            return null
        }

        val name = element.name
        val scopeChain = labelScopeChain(element)
        for (scope in scopeChain) {
            labelsDeclaredInScope(scope, name).firstOrNull()?.let { return it }
        }
        return null
    }

    fun labelScopeChain(element: PsiElement): Sequence<PsiElement> = sequence {
        val anchor = scopeAnchor(element)
        val root = labelVisibilityRoot(anchor) ?: return@sequence
        var current: PsiElement? = LuaLexicalNameResolver.nearestLexicalScope(anchor)
        while (current != null) {
            yield(current)
            if (current == root) {
                break
            }
            current = LuaLexicalNameResolver.nearestLexicalScope(current.parent)
        }
    }

    fun labelVisibilityRoot(element: PsiElement): PsiElement? {
        val anchor = scopeAnchor(element)
        val functionBody = PsiTreeUtil.getParentOfType(anchor, LuaFunctionBody::class.java)
        if (functionBody != null) {
            return PsiTreeUtil.findChildOfType(functionBody, LuaBlock::class.java)
        }
        return PsiTreeUtil.getParentOfType(anchor, LuaChunk::class.java)
    }

    /** A caret on whitespace after `goto` or a statement is at the end of the previous visible
     *  token's statement, whose block decides what labels are in scope. */
    private fun scopeAnchor(element: PsiElement): PsiElement =
        if (element.text.isBlank()) PsiTreeUtil.prevVisibleLeaf(element) ?: element else element

    /** The labels of [name] that [scope] itself declares, its own blocks, not the inner
     *  scopes'. */
    fun labelsDeclaredInScope(scope: PsiElement, name: String): List<LuaIdentifier> =
        labelsDeclaredInScope(scope).filter { it.name == name }

    /** The labels [scope] itself declares, not the inner scopes'. */
    private fun labelsDeclaredInScope(scope: PsiElement): List<LuaIdentifier> =
        PsiTreeUtil.findChildrenOfType(scope, LuaIdentifier::class.java)
            .filter {
                LuaIdentifierRoles.isLabel(it) &&
                    LuaLexicalNameResolver.nearestLexicalScope(it) == scope
            }
}
