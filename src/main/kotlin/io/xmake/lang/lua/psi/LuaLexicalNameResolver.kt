package io.xmake.lang.lua.psi

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.ResolveState
import com.intellij.psi.scope.PsiScopeProcessor
import com.intellij.psi.util.PsiTreeUtil

/** Lexical bindings only. The analysis layer handles implicit global assignments. */
object LuaLexicalNameResolver {
    fun findVisibleLexicalDeclaration(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset
    ): LuaIdentifier? {
        var result: LuaIdentifier? = null
        val match = object : PsiScopeProcessor {
            override fun execute(element: PsiElement, state: ResolveState): Boolean {
                if (element !is LuaIdentifier || element.name != name) return true
                result = element
                return false
            }
        }
        processVisibleLexicalDeclarations(place, match, beforeOffset = beforeOffset)
        return result
    }

    fun processVisibleLexicalDeclarations(
        place: PsiElement,
        processor: PsiScopeProcessor,
        state: ResolveState = ResolveState.initial(),
        beforeOffset: Int = place.textOffset
    ): Boolean {
        val scopeState = LuaLexicalDeclarations.stateForResolvedDeclarations(state, beforeOffset)
        for ((scope, lastParent) in lexicalScopeChain(place)) {
            ProgressManager.checkCanceled()
            if (!scope.processDeclarations(processor, scopeState, lastParent, place)) return false

            // Block locals shadow the enclosing function's parameters.
            val body = (scope as? LuaBlock)?.parent as? LuaFunctionBody ?: continue
            if (!body.processDeclarations(processor, scopeState, scope, place)) return false
        }
        return true
    }

    fun hasVisibleLexicalDeclaration(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset
    ): Boolean = findVisibleLexicalDeclaration(place, name, beforeOffset) != null

    private data class LexicalScopeFrame(val scope: PsiElement, val lastParent: PsiElement?)

    private fun lexicalScopeChain(element: PsiElement): Sequence<LexicalScopeFrame> = sequence {
        // The `until` condition sees the body's locals even though the PSI puts it outside the block.
        repeatConditionBlock(element)?.let { yield(LexicalScopeFrame(it, lastParent = null)) }

        var inner = element
        var scope = nearestLexicalScope(inner)
        while (scope != null) {
            yield(LexicalScopeFrame(scope, directChildAncestor(scope, inner)))
            inner = scope
            scope = nearestLexicalScope(scope.parent)
        }
    }

    private fun repeatConditionBlock(element: PsiElement): LuaBlock? {
        val statements = generateSequence(element) { it.parent }
            .takeWhile { it !is LuaBlock && it !is LuaChunk }
            .filterIsInstance<LuaStatement>()
        for (statement in statements) {
            if (LuaPsiVisibleLeaves.firstWithin(statement)?.text != "repeat") continue
            val block = PsiTreeUtil.getChildOfType(statement, LuaBlock::class.java) ?: continue
            if (element.textOffset >= block.textRange.endOffset) return block
        }
        return null
    }

    /** The nearest scope a name declared at [element] lives in, a block or the chunk. */
    internal fun nearestLexicalScope(element: PsiElement?): PsiElement? {
        return PsiTreeUtil.getParentOfType(element, LuaBlock::class.java, LuaChunk::class.java)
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
