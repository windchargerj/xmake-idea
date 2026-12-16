package io.xmake.lang.xmake.analysis.script.imports

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.analysis.calls.LuaFunctionDeclarationScanner
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaFunctionDefinition
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement

/** Follow named calls first, then collect calls in source order, including retained callbacks. */
internal object PsiScriptExecutionBoundary {

    fun reachableCalls(root: PsiElement): List<LuaFunctionCall> {
        val bodies = Reachability(root).reachableBodies()
        return CallCollector(bodies).collect(root)
    }

    private class Reachability(private val root: PsiElement) {
        // The scanner indexes all declarations. CallCollector skips dead blocks when walking
        // a scope, but a named function in such a block can still lead us to callees elsewhere.
        private val declarations = LuaFunctionDeclarationScanner.scan(root)
            ?.declarations.orEmpty()
            .groupBy { it.path.joinToString(".") }

        fun reachableBodies(): Set<LuaFunctionBody> = buildSet {
            val rootCalls = CallCollector().collect(root)
            retainCallbacks(rootCalls)

            val pending = ArrayDeque<PendingBody>()
            for (call in rootCalls) {
                ProgressManager.checkCanceled()
                pending.enqueueCallees(call.textRange.startOffset, calledPath(call))
            }
            while (pending.isNotEmpty()) {
                ProgressManager.checkCanceled()
                val (body, executionOffset) = pending.removeLast()
                if (!add(body)) continue

                // A nested call sees declarations available when the outer call runs.
                for (call in CallCollector().collect(body)) {
                    pending.enqueueCallees(executionOffset, calledPath(call))
                }
            }
        }

        // Without a catalog, any direct function argument could be a hook, including custom hooks.
        private fun MutableSet<LuaFunctionBody>.retainCallbacks(calls: List<LuaFunctionCall>) {
            for (call in calls) {
                ProgressManager.checkCanceled()
                for (argument in call.arguments) {
                    val body = PsiTreeUtil.findChildOfType(argument, LuaFunctionBody::class.java) ?: continue
                    if (argument.text.trim() == body.parent.text) add(body)
                }
            }
        }

        private data class PendingBody(val body: LuaFunctionBody, val executionOffset: Int)

        private fun ArrayDeque<PendingBody>.enqueueCallees(executionOffset: Int, name: String?) {
            if (name == null) return
            for (declaration in declarations[name].orEmpty()) {
                if (declaration.statement.textOffset > executionOffset) continue
                val body = PsiTreeUtil.findChildOfType(declaration.statement, LuaFunctionBody::class.java) ?: continue
                addLast(PendingBody(body, executionOffset))
            }
        }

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
                    ?: break
                parts.addFirst(previous.name)
                identifier = previous
            }
            return parts.joinToString(".")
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
                    is LuaFunctionDefinition -> {
                        if (reachableBodies == null) continue
                        val body = PsiTreeUtil.getChildOfType(child, LuaFunctionBody::class.java)
                        if (body != null && body in reachableBodies) walk(body)
                    }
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
            if (LuaIdentifierRoles.isFunctionDeclarationStatement(statement)) {
                if (reachableBodies == null) return
                val body = PsiTreeUtil.findChildOfType(statement, LuaFunctionBody::class.java)
                if (body != null && body in reachableBodies) walk(body)
                return
            }

            val flow = LuaLiteralBranches.of(statement) as? LuaLiteralBranches.If ?: return walk(statement)
            for (branch in flow.branches) {
                val canRun = branch.verdict != LuaLiteralBranches.Verdict.NEVER
                // Only the final pass records conditions of branches known to be unreachable.
                if (canRun || reachableBodies != null) branch.condition?.let(::walk)
                if (canRun) walk(branch.block)
            }
        }
    }
}
