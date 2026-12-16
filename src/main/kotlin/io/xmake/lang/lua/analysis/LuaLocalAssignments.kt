package io.xmake.lang.lua.analysis

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement

/** A write changes the value of a lexical binding without changing its declaration. */
internal object LuaLocalAssignments {
    private val writesKey = Key.create<CachedValue<Map<String, List<Write>>>>("lua.local.writes")

    /** The initializer or assignment supplying a read. Null means the last write is uncertain. */
    fun valueSource(declaration: LuaIdentifier, place: PsiElement, beforeOffset: Int): LuaIdentifier? {
        if (!LuaIdentifierRoles.isLexicalBinding(declaration)) return declaration
        val writes = writesByName(declaration.containingFile)[declaration.name] ?: return declaration
        val function = declaration.enclosingFunction()
        val captured = place.enclosingFunction() != function
        var source: LuaIdentifier? = declaration
        for (write in writes) {
            ProgressManager.checkCanceled()
            if (write.target.textOffset <= declaration.textOffset) continue
            if (write.declaration != declaration) continue
            // Source order does not determine when a closure reads or changes a captured local.
            if (captured) return null
            if (write.target.enclosingFunction() != function) {
                if (write.target.textOffset < beforeOffset) return null
                continue
            }
            source = when (write.effectAt(declaration, beforeOffset)) {
                Effect.DEFINITE -> write.target
                Effect.POSSIBLE -> null
                Effect.NONE -> source
            }
        }
        return source
    }

    private enum class Effect { NONE, POSSIBLE, DEFINITE }

    private class Write(val target: LuaIdentifier, private val statement: LuaStatement) {
        // Resolve only names that are actually queried. A shadow's writes belong to its own declaration.
        val declaration by lazy { LuaNameVisibility.resolveBinding(target, environment = null) }

        fun effectAt(local: LuaIdentifier, offset: Int): Effect {
            // All RHS expressions see the values preceding the entire assignment, including swaps.
            val completed = statement.textRange.endOffset <= offset
            var effect = if (completed) Effect.DEFINITE else Effect.NONE
            var block = statement.parent as? LuaBlock
            while (block != null) {
                val owner = block.parent as? LuaStatement ?: break
                if (PsiTreeUtil.isAncestor(block, local, false)) break
                val inside = block.textRange.containsOffset(offset)
                when (val flow = LuaLiteralBranches.of(owner)) {
                    LuaLiteralBranches.Unconditional -> Unit
                    LuaLiteralBranches.Uncertain -> {
                        // A later write in a loop may have run on a previous iteration.
                        if (owner.textOffset < offset && (!inside || effect == Effect.NONE)) {
                            effect = Effect.POSSIBLE
                        }
                    }
                    is LuaLiteralBranches.If -> if (!inside) {
                        val verdict = flow.branches.firstOrNull { it.block == block }?.verdict
                        when {
                            verdict == LuaLiteralBranches.Verdict.NEVER -> return Effect.NONE
                            // A sibling branch cannot reach this read during the same iteration.
                            owner.textRange.containsOffset(offset) -> effect = Effect.NONE
                            verdict != LuaLiteralBranches.Verdict.ALWAYS && completed -> effect = Effect.POSSIBLE
                        }
                    }
                }
                block = owner.parent as? LuaBlock
            }
            return effect
        }
    }

    private fun PsiElement.enclosingFunction() = PsiTreeUtil.getParentOfType(this, LuaFunctionBody::class.java)

    private fun writesByName(file: PsiFile): Map<String, List<Write>> =
        CachedValuesManager.getCachedValue(file, writesKey) {
            val writes = mutableMapOf<String, MutableList<Write>>()
            PsiTreeUtil.processElements(file) { element ->
                if (element is LuaIdentifier && LuaIdentifierRoles.isNameWrite(element)) {
                    ProgressManager.checkCanceled()
                    val statement = PsiTreeUtil.getParentOfType(element, LuaStatement::class.java)
                    if (statement != null) {
                        writes.getOrPut(element.name) { mutableListOf() }.add(Write(element, statement))
                    }
                }
                true
            }
            CachedValueProvider.Result.create(writes, file)
        }
}
