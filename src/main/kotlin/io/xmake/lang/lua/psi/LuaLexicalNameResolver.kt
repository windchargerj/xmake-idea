package io.xmake.lang.lua.psi

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.ResolveState
import com.intellij.psi.scope.PsiScopeProcessor
import com.intellij.psi.util.PsiTreeUtil

/**
 * Pure PSI lexical-name visibility for Lua declarations.
 *
 * This intentionally models only lexical declarations. Global assignment recovery
 * stays in higher-level analyzers so declarations packages can reuse this fact
 * model without depending on analysis.
 */
object LuaLexicalNameResolver {
    private data class LexicalScopeFrame(
        val scope: PsiElement,
        val lastParent: PsiElement?
    )

    fun findVisibleLexicalDeclaration(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset
    ): LuaIdentifier? {
        var result: LuaIdentifier? = null
        processVisibleLexicalDeclarations(
            place = place,
            processor = object : PsiScopeProcessor {
                override fun execute(element: PsiElement, state: ResolveState): Boolean {
                    val declaration = element as? LuaIdentifier ?: return true
                    if (declaration.name != name) {
                        return true
                    }
                    result = declaration
                    return false
                }
            },
            beforeOffset = beforeOffset
        )
        return result
    }

    fun processVisibleLexicalDeclarations(
        place: PsiElement,
        processor: PsiScopeProcessor,
        state: ResolveState = ResolveState.initial(),
        beforeOffset: Int = place.textOffset
    ): Boolean {
        val scopeState = LuaLexicalDeclarations.stateForResolvedDeclarations(state, beforeOffset)
        for (scope in lexicalScopeChain(place)) {
            ProgressManager.checkCanceled()
            if (!scope.scope.processDeclarations(processor, scopeState, scope.lastParent, place)) {
                return false
            }
            val functionBody = directFunctionBody(scope.scope)
            if (functionBody != null && !functionBody.processDeclarations(processor, scopeState, scope.scope, place)) {
                return false
            }
        }
        return true
    }

    fun hasVisibleLexicalDeclaration(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset
    ): Boolean = findVisibleLexicalDeclaration(place, name, beforeOffset) != null

    private fun lexicalScopeChain(element: PsiElement): Sequence<LexicalScopeFrame> = sequence {
        var currentPlace = element
        var current: PsiElement? = nearestLexicalScope(currentPlace)
        while (current != null) {
            yield(LexicalScopeFrame(scope = current, lastParent = directChildAncestor(current, currentPlace)))
            currentPlace = current
            current = nearestLexicalScope(current.parent)
        }
    }

    /** The nearest scope a name declared at [element] lives in, a block or the chunk. */
    internal fun nearestLexicalScope(element: PsiElement?): PsiElement? {
        return PsiTreeUtil.getParentOfType(element, LuaBlock::class.java, LuaChunk::class.java)
    }

    private fun directFunctionBody(scope: PsiElement): LuaFunctionBody? {
        return (scope as? LuaBlock)?.parent as? LuaFunctionBody
    }

    private fun directChildAncestor(scope: PsiElement, element: PsiElement): PsiElement? {
        if (scope == element) {
            return null
        }
        var current: PsiElement? = element
        while (current != null && current.parent != scope) {
            current = current.parent
        }
        return current
    }
}
