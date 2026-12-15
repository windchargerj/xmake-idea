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

    /** Labels visible from [place]: every declaration in the label scope chain, in block order. */
    fun visibleLabelNames(place: PsiElement): List<String> {
        val seen = linkedSetOf<String>()
        for (scope in labelScopeChain(place)) {
            PsiTreeUtil.findChildrenOfType(scope, LuaIdentifier::class.java)
                .filter(LuaIdentifierRoles::isLabel)
                .forEach { seen.add(it.text) }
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
        val root = labelVisibilityRoot(element) ?: return@sequence
        var current: PsiElement? = LuaLexicalNameResolver.nearestLexicalScope(element)
        while (current != null) {
            yield(current)
            if (current == root) {
                break
            }
            current = LuaLexicalNameResolver.nearestLexicalScope(current.parent)
        }
    }

    fun labelVisibilityRoot(element: PsiElement): PsiElement? {
        val functionBody = PsiTreeUtil.getParentOfType(element, LuaFunctionBody::class.java)
        if (functionBody != null) {
            return PsiTreeUtil.findChildOfType(functionBody, LuaBlock::class.java)
        }
        return PsiTreeUtil.getParentOfType(element, LuaChunk::class.java)
    }

    /** The labels of [name] that [scope] itself declares, its own blocks, not the inner
     *  scopes'. */
    fun labelsDeclaredInScope(scope: PsiElement, name: String): List<LuaIdentifier> =
        PsiTreeUtil.findChildrenOfType(scope, LuaIdentifier::class.java)
            .filter {
                it.name == name &&
                    LuaIdentifierRoles.isLabel(it) &&
                    LuaLexicalNameResolver.nearestLexicalScope(it) == scope
            }
}
