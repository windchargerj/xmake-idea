package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.lua.psi.shape.LuaLiteralKind
import io.xmake.lang.xmake.analysis.calls.CallBindings
import io.xmake.lang.xmake.analysis.calls.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.calls.ScopeOnReturn
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.NameContext
import io.xmake.shared.XMAKE_LUA_FILE_NAME

/** Both queries need the environment in which Lua evaluates entry arguments. */
internal sealed class ScopeOutput {
    protected val entryInputs = mutableMapOf<LuaStatement, DescriptionScopeFlow>()

    fun recordEntry(statement: LuaStatement, input: DescriptionScopeFlow) {
        entryInputs[statement] = input
    }
}

private class ExecutionViews : ScopeOutput() {
    val calls = mutableMapOf<LuaFunctionCall, ApiLookupView>()

    fun record(call: LuaFunctionCall, current: DescriptionScopeFlow) {
        calls[call] = (entryInputs.forArgument(call) ?: current).lookupView()
    }
}

/** Traverse the same statements and branches for a whole file or one execution of a block. */
internal class XMakePsiDomainInterpreter private constructor(
    private val scopeKinds: Collection<String>,
    private val bindings: DescriptionBindings,
    private val output: ScopeOutput,
) {
    companion object {
        fun interpret(
            file: PsiFile,
            scopeKinds: Collection<String> = emptyList(),
            bindings: DescriptionBindings = file.descriptionBindings(),
        ): PsiScopeSnapshot = collectRegions(file, scopeKinds, bindings).snapshot

        fun collectRegions(file: PsiFile, scopeKinds: Collection<String>, bindings: DescriptionBindings): ScopeRegions {
            val collector = ScopeRegionCollector(file)
            val interpreter = XMakePsiDomainInterpreter(scopeKinds, bindings, collector)
            val root = PsiTreeUtil.findChildOfType(file, LuaBlock::class.java)
            if (root != null) interpreter.visitBlock(root, DescriptionScopeFlow.global, file.textLength)
            return collector.build(scopeKinds, bindings)
        }

        /** Only calls observed in this execution participate. Nested functions run separately. */
        fun projectExecution(
            block: LuaBlock,
            bindings: DescriptionBindings,
            entry: ApiLookupView,
        ): Map<LuaFunctionCall, ApiLookupView> {
            val views = ExecutionViews()
            val interpreter = XMakePsiDomainInterpreter(projectScopeKinds(block.containingFile), bindings, views)
            interpreter.visitBlock(block, DescriptionScopeFlow.atEntry(entry), block.textRange.endOffset)
            return views.calls
        }
    }

    private fun visitBlock(block: LuaBlock, initial: DescriptionScopeFlow, end: Int) {
        val cursor = Cursor(initial)
        cursor.visitChildren(block)
        cursor.finish(end)
    }

    private inner class Cursor(initial: DescriptionScopeFlow, val conditional: Boolean = false) {
        private val ranges = (output as? ScopeRegionCollector)?.OpenRanges(initial)
        var flow = initial
            private set

        fun enter(statement: LuaStatement, next: DescriptionScopeFlow) {
            output.recordEntry(statement, flow)
            moveTo(next, statement.textRange.startOffset)
        }

        fun moveTo(next: DescriptionScopeFlow, offset: Int) {
            if (flow.samePaths(next)) return
            flow = ranges?.moveTo(next, offset) ?: next
        }

        fun finish(end: Int) {
            ranges?.finish(end)
        }

        fun reportIssue(callee: PsiElement, message: String) {
            if (!conditional && output is ScopeRegionCollector) output.reportIssue(callee, message)
        }
    }

    private enum class WalkMode { DESCRIPTION, CALLBACKS_ONLY, SCRIPT }

    private fun Cursor.visitChildren(element: PsiElement, mode: WalkMode = WalkMode.DESCRIPTION) {
        for (child in element.children) {
            ProgressManager.checkCanceled()
            when (child) {
                is LuaStatement if mode == WalkMode.DESCRIPTION -> visitStatement(child)
                is LuaFunctionCall -> {
                    if (output is ExecutionViews && child in bindings.calls) output.record(child, flow)
                    visitChildren(child, mode)
                }
                is LuaFunctionBody -> visitFunctionBody(child, mode)
                else -> visitChildren(child, mode)
            }
        }
    }

    private fun Cursor.visitStatement(statement: LuaStatement) {
        when (val branches = LuaLiteralBranches.of(statement)) {
            LuaLiteralBranches.Unconditional -> visitDescriptionStatement(statement)
            LuaLiteralBranches.Uncertain -> {
                val outcomes = listOf(flow, visitPossibleBranch(statement))
                moveTo(flow.join(outcomes), statement.textRange.endOffset)
            }
            is LuaLiteralBranches.If -> {
                for (condition in branches.conditionsEvaluatedOnEveryLoad) {
                    visitChildren(condition, WalkMode.CALLBACKS_ONLY)
                }
                branches.blockThatAlwaysRuns?.let { return visitChildren(it) }

                val outcomes = buildList {
                    if (branches.canSkipAll) add(flow)
                    for ((_, block, verdict) in branches.branches) {
                        if (verdict == LuaLiteralBranches.Verdict.MAYBE) add(visitPossibleBranch(block))
                    }
                }
                moveTo(flow.join(outcomes), statement.textRange.endOffset)
            }
        }
    }

    private fun Cursor.visitPossibleBranch(element: PsiElement): DescriptionScopeFlow {
        val branch = Cursor(flow, conditional = true)
        branch.visitChildren(element)
        val outcome = branch.flow
        branch.finish(element.textRange.endOffset)
        return outcome
    }

    private fun Cursor.visitDescriptionStatement(statement: LuaStatement) {
        val call = statement.call ?: return visitChildren(statement)
        val targets = bindings.builtinCandidate(call) ?: return visitChildren(statement)
        if (!targets.mayCallLua) return visitBuiltin(statement, call, targets)

        // The same statement can open a scope on one load and be ordinary Lua on another.
        val branch = Cursor(flow, conditional = true)
        branch.visitBuiltin(statement, call, targets)
        val joined = flow.join(listOf(flow, branch.flow))
        branch.finish(statement.textRange.endOffset)
        moveTo(joined, statement.textRange.endOffset)
    }

    private fun Cursor.visitBuiltin(statement: LuaStatement, call: LuaFunctionCall, targets: CallBindings) {
        val callee = call.calledFunction ?: return visitChildren(statement)
        val range = statement.textRange
        when (val scope = DescriptionScopeCallClassifier.classify(callee.name, scopeKinds)) {
            is DescriptionScopeCall.ConfigurationEntry -> {
                val entry = ConfigurationEntryCallParser.parse(scope, callee.name, call, nameContext(call))
                entry.entryIssueMessage?.let { reportIssue(callee, it) }
                if (!entry.opensScope) return visitChildren(statement)

                enter(statement, flow.configure(entry, range.startOffset))
                visitChildren(statement)
                if (entry.closesScopeOnReturn || ScopeOnReturn.CLOSE in targets.namedBodyReturns) {
                    closeEntry(targets, flow.clearConfiguration(), range.endOffset)
                }
            }

            is DescriptionScopeCall.ConfigurationEnd -> {
                visitChildren(statement)
                if (!flow.canClose(scope.scopeKind)) reportUnmatched(callee)
                // Even a mismatched end clears the active configuration.
                moveTo(flow.clearConfiguration(), range.endOffset)
            }

            DescriptionScopeCall.NamespaceEntry -> {
                val name = DomainRegionCalls.declaredName(call)
                enter(statement, flow.enterNamespace(name, range.startOffset))
                visitChildren(statement)
                if (ScopeOnReturn.CLOSE in targets.namedBodyReturns ||
                    LuaCallArgumentShapes.argumentKind(call, 1) == LuaLiteralKind.FUNCTION
                ) {
                    closeEntry(targets, flow.leaveNamespace(opening = range.startOffset), range.endOffset)
                }
            }

            DescriptionScopeCall.NamespaceEnd -> {
                if (!flow.hasNamespace) reportUnmatched(callee)
                moveTo(flow.beforeNamespaceEnd(), range.startOffset)
                visitChildren(statement)
                moveTo(flow.leaveNamespace(), range.endOffset)
            }

            null -> visitChildren(statement)
        }
    }

    private fun Cursor.nameContext(call: LuaFunctionCall): NameContext {
        if (flow.inheritsCaller || flow.hasNamespace) return NameContext.POSSIBLY_NAMESPACED
        // A file walk starts at global even when an include can supply a namespace.
        if (output is ExecutionViews) return NameContext.GLOBAL
        val file = call.containingFile.virtualFile ?: return NameContext.POSSIBLY_NAMESPACED
        val root = DescriptionProjects.rootDirectory(call)?.findChild(XMAKE_LUA_FILE_NAME)
        return if (file == root) NameContext.GLOBAL else NameContext.POSSIBLY_NAMESPACED
    }

    private fun Cursor.closeEntry(targets: CallBindings, closed: DescriptionScopeFlow, end: Int) {
        val next = if (ScopeOnReturn.KEEP_OPEN in targets.namedBodyReturns) flow.join(listOf(flow, closed)) else closed
        moveTo(next, end)
    }

    private fun Cursor.reportUnmatched(callee: LuaIdentifier) {
        reportIssue(callee, "Unmatched '${callee.name}'; current domain is ${flow.describe()}.")
    }

    private fun Cursor.visitFunctionBody(body: LuaFunctionBody, mode: WalkMode) {
        val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
        // Inside a hook, even a call spelled target(...) is ordinary Lua.
        if (mode == WalkMode.SCRIPT) return visitLocalFunction(body, block, WalkMode.CALLBACKS_ONLY)

        when (val role = XMakeCallbackRoles.of(body, scopeKinds, bindings)) {
            is XMakeCallbackRole.DescriptionBody -> visitChildren(block, mode)
            is XMakeCallbackRole.ScriptHook -> {
                if (output !is ScopeRegionCollector) return
                output.script(body.textRange, block, flow.scriptView())
                visitChildren(block, WalkMode.SCRIPT)
            }
            is XMakeCallbackRole.PlainFunction -> {
                val bodyMode = if (role.ignoredByEntry) WalkMode.CALLBACKS_ONLY else mode
                visitLocalFunction(body, block, bodyMode)
            }
        }
    }

    private fun Cursor.visitLocalFunction(body: LuaFunctionBody, block: LuaBlock, mode: WalkMode) {
        if (output !is ScopeRegionCollector) return
        output.localFunction(body, block)
        // Keep the definition's namespace. Call sites supply the function's configuration later.
        val local = Cursor(flow.enterFunction(), conditional)
        local.visitChildren(block, mode)
        local.finish(block.textRange.endOffset)
    }
}
