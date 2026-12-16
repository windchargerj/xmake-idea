package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.analysis.calls.LuaFunctionDeclarationScanner
import io.xmake.lang.lua.analysis.calls.reachabilityAt
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.directFunctionBody

/** Discover which function bodies can run, then read calls in source order for import lookup. */
internal object PsiScriptExecutionBoundary {

    fun reachableCalls(root: PsiElement): List<LuaFunctionCall> {
        val bodies = Reachability(root).reachableBodies()
        return CallCollector(bodies).collect(root)
    }

    private class Reachability(private val root: PsiElement) {
        private val writes = LuaFunctionDeclarationScanner.scan(root)?.writes.orEmpty()
            .groupBy { it.path.joinToString(".") { name -> name.name } }
            .filterValues { candidates -> candidates.any { it.body != null } }
        private val bindings = mutableMapOf<LuaIdentifier, LuaIdentifier?>()

        fun reachableBodies(): Set<LuaFunctionBody> = buildSet {
            val pending = ArrayDeque<PendingBody>()
            for (call in CallCollector().collect(root)) {
                ProgressManager.checkCanceled()
                // Each group in a chain can receive callbacks. Fields and operands are not arguments.
                for (group in call.argumentLists) {
                    for (argument in group.arguments) argument.directFunctionBody()?.let(::add)
                }
                pending.enqueueCallees(call, call.textOffset)
            }

            // Calls on opposite sides of a redefinition may reach different helpers.
            val visited = mutableSetOf<PendingBody>()
            val calls = mutableMapOf<LuaFunctionBody, List<LuaFunctionCall>>()
            while (pending.isNotEmpty()) {
                ProgressManager.checkCanceled()
                val next = pending.removeLast()
                if (!visited.add(next)) continue
                add(next.body)
                val nested = calls.getOrPut(next.body) { CallCollector().collect(next.body) }
                for (call in nested) {
                    pending.enqueueCallees(call, next.executionOffset)
                }
            }
        }

        private data class PendingBody(val body: LuaFunctionBody, val executionOffset: Int)

        private fun ArrayDeque<PendingBody>.enqueueCallees(call: LuaFunctionCall, executionOffset: Int) {
            val path = calledPath(call) ?: return
            val candidates = writes[path] ?: return
            val receiver = call.firstChild as? LuaIdentifier ?: return
            val binding = receiver.lexicalBinding()
            val caller = call.enclosingFunction()
            for (write in candidates.asReversed()) {
                ProgressManager.checkCanceled()
                val scope = write.statement.enclosingFunction()
                if (scope != null && !PsiTreeUtil.isAncestor(scope, call, true)) continue
                // The RHS sees the previous value. Captures see chunk writes up to the outer call.
                val offset = if (scope == caller) call.textOffset else executionOffset
                val verdict = write.statement.reachabilityAt(offset)
                if (verdict == LuaLiteralBranches.Verdict.NEVER) continue
                val target = if (write.declaresLocal) write.bareName else write.path.first().lexicalBinding()
                if (target != binding) continue
                write.body?.let { addLast(PendingBody(it, executionOffset)) }
                if (verdict == LuaLiteralBranches.Verdict.ALWAYS) break
            }
        }

        private fun LuaIdentifier.lexicalBinding(): LuaIdentifier? {
            if (this !in bindings) bindings[this] = LuaLexicalNameResolver.findVisibleLexicalDeclaration(this, name)
            return bindings[this]
        }

        private fun PsiElement.enclosingFunction() = PsiTreeUtil.getParentOfType(this, LuaFunctionBody::class.java)

        // Only dotted paths can match declarations. A colon dispatches a method on its receiver.
        private fun calledPath(call: LuaFunctionCall): String? {
            val last = call.calledFunction ?: return null
            if (LuaPsiVisibleLeaves.previousWithin(last, call)?.text == ":") return null
            val parts = ArrayDeque(listOf(last.name))
            var identifier = last
            while (true) {
                val dot = LuaPsiVisibleLeaves.previousWithin(identifier, call)
                    ?.takeIf { it.text == "." }
                    ?: break
                val previous = LuaPsiVisibleLeaves.previousWithin(dot, call) as? LuaIdentifier
                    ?: return null
                parts.addFirst(previous.name)
                identifier = previous
            }
            return parts.joinToString(".").takeIf { identifier == call.firstChild }
        }
    }

    /** Discovery stops at function boundaries. The final pass enters only the selected bodies. */
    private class CallCollector(private val reachableBodies: Set<LuaFunctionBody>? = null) {
        private val calls = mutableListOf<LuaFunctionCall>()

        fun collect(root: PsiElement): List<LuaFunctionCall> {
            walk(root)
            return calls
        }

        private fun walk(element: PsiElement) {
            ProgressManager.checkCanceled()
            for (child in element.children) {
                when (child) {
                    is LuaFunctionBody -> if (reachableBodies?.contains(child) == true) walk(child)
                    is LuaStatement -> walkStatement(child)
                    else -> {
                        if (child is LuaFunctionCall) calls += child
                        walk(child)
                    }
                }
            }
        }

        private fun walkStatement(statement: LuaStatement) {
            ProgressManager.checkCanceled()
            val flow = LuaLiteralBranches.of(statement) as? LuaLiteralBranches.If ?: return walk(statement)
            for ((condition, block, verdict) in flow.branches) {
                val canRun = verdict != LuaLiteralBranches.Verdict.NEVER
                // Only the final pass records conditions of branches known to be unreachable.
                if (canRun || reachableBodies != null) condition?.let(::walk)
                if (canRun) walk(block)
            }
        }
    }
}
