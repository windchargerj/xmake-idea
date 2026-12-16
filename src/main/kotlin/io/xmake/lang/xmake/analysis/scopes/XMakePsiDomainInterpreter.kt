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

/** Traverse the same statements and branches for a whole file or one execution of a block. */
internal class XMakePsiDomainInterpreter private constructor(
    private val scopeKinds: Collection<String>,
    private val bindings: DescriptionBindings,
    private val editor: ScopeRegionCollector? = null,
) {
    private val execution = mutableMapOf<LuaFunctionCall, ApiLookupView>()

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
            if (root != null) interpreter.Cursor(DescriptionScopeFlow.global).visitBlock(root, file.textLength)
            return collector.build(scopeKinds, bindings)
        }

        /** Only calls observed in this execution participate. Nested functions run separately. */
        fun projectExecution(
            block: LuaBlock,
            bindings: DescriptionBindings,
            entry: ApiLookupView,
        ): Map<LuaFunctionCall, ApiLookupView> {
            val initial = DescriptionScopeFlow.atEntry(entry) ?: return emptyMap()
            val interpreter = XMakePsiDomainInterpreter(projectScopeKinds(block.containingFile), bindings)
            interpreter.Cursor(initial).visitBlock(block)
            return interpreter.execution
        }
    }

    private inner class Cursor(initial: DescriptionScopeFlow, val conditional: Boolean = false) {
        private val ranges = editor?.OpenRanges(initial)
        var flow = initial
            private set

        fun visitBlock(block: LuaBlock, end: Int = block.textRange.endOffset, mode: WalkMode = WalkMode.DESCRIPTION) {
            visitChildren(block, mode)
            ranges?.finish(end)
        }

        fun moveTo(next: DescriptionScopeFlow, offset: Int) {
            if (flow.samePaths(next)) return
            flow = ranges?.moveTo(next, offset) ?: next
        }

        fun possibleBranch(
            element: PsiElement,
            visit: Cursor.() -> Unit = { visitChildren(element) },
        ): DescriptionScopeFlow {
            val branch = Cursor(flow, conditional = true)
            branch.visit()
            branch.ranges?.finish(element.textRange.endOffset)
            return branch.flow
        }

        fun reportIssue(callee: PsiElement, message: String) {
            if (!conditional) editor?.reportIssue(callee, message)
        }
    }

    private enum class WalkMode { DESCRIPTION, CALLBACKS_ONLY, SCRIPT }

    private fun Cursor.visitChildren(
        element: PsiElement,
        mode: WalkMode = WalkMode.DESCRIPTION,
        argumentInput: DescriptionScopeFlow? = null,
    ) {
        for (child in element.children) {
            ProgressManager.checkCanceled()
            if (editor == null && child is LuaFunctionCall && child in bindings.calls) {
                val scope = if (element is LuaStatement) flow else argumentInput ?: flow
                execution[child] = scope.lookupView
            }
            when (child) {
                is LuaStatement if mode == WalkMode.DESCRIPTION -> visitStatement(child)
                is LuaFunctionBody -> visitFunctionBody(child, mode)
                else -> visitChildren(child, mode, argumentInput)
            }
        }
    }

    private fun Cursor.visitStatement(statement: LuaStatement) {
        when (val branches = LuaLiteralBranches.of(statement)) {
            LuaLiteralBranches.Unconditional -> visitDescriptionStatement(statement)
            LuaLiteralBranches.Uncertain -> {
                val outcomes = listOf(flow, possibleBranch(statement))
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
                        if (verdict == LuaLiteralBranches.Verdict.MAYBE) add(possibleBranch(block))
                    }
                }
                moveTo(flow.join(outcomes), statement.textRange.endOffset)
            }
        }
    }

    private fun Cursor.visitDescriptionStatement(statement: LuaStatement) {
        val call = statement.call ?: return visitChildren(statement)
        val targets = bindings.builtinCandidate(call) ?: return visitChildren(statement)
        if (!targets.mayCallLua) return visitBuiltin(statement, call, targets)

        // The same statement can open a scope on one load and be ordinary Lua on another.
        val builtin = possibleBranch(statement) { visitBuiltin(statement, call, targets) }
        moveTo(flow.join(listOf(flow, builtin)), statement.textRange.endOffset)
    }

    // The entry and its callback see the new scope. Lua evaluates all argument expressions
    // in the previous one, including arguments written after the callback.
    private fun Cursor.visitEntry(statement: LuaStatement, next: DescriptionScopeFlow) {
        val input = flow
        if (editor != null) editor.entryInputs[statement] = input
        moveTo(next, statement.textRange.startOffset)
        visitChildren(statement, argumentInput = input)
    }

    private fun Cursor.visitBuiltin(statement: LuaStatement, call: LuaFunctionCall, targets: CallBindings) {
        val callee = call.calledFunction ?: return visitChildren(statement)
        val range = statement.textRange
        when (val scope = DescriptionScopeCallClassifier.classify(callee.name, scopeKinds)) {
            is DescriptionScopeCall.ConfigurationEntry -> {
                val entry = ConfigurationEntryCallParser.parse(scope, callee.name, call, nameContext(call))
                entry.entryIssueMessage?.let { reportIssue(callee, it) }
                if (!entry.opensScope) return visitChildren(statement)

                visitEntry(statement, flow.configure(entry, range.startOffset))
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
                visitEntry(statement, flow.enterNamespace(name, range.startOffset))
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
        if (flow.inheritedFrom != null || flow.hasNamespace) return NameContext.POSSIBLY_NAMESPACED
        // A file walk starts at global even when an include can supply a namespace.
        if (editor == null) return NameContext.GLOBAL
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
        if (mode == WalkMode.SCRIPT) return visitLocalFunction(body, block, mode)

        when (val role = XMakeCallbackRoles.of(body, scopeKinds, bindings)) {
            is XMakeCallbackRole.DescriptionBody -> visitChildren(block, mode)
            is XMakeCallbackRole.ScriptHook -> {
                if (editor == null) return
                editor.script(body.textRange, block, flow.scriptView())
                visitChildren(block, WalkMode.SCRIPT)
            }
            is XMakeCallbackRole.PlainFunction -> {
                val bodyMode = if (role.ignoredByEntry) WalkMode.CALLBACKS_ONLY else mode
                visitLocalFunction(body, block, bodyMode)
            }
        }
    }

    private fun Cursor.visitLocalFunction(body: LuaFunctionBody, block: LuaBlock, mode: WalkMode) {
        if (editor == null) return
        // Keep the definition's namespace. Call sites supply the function's configuration later.
        val definition = if (mode == WalkMode.SCRIPT) flow.scriptView() else flow.lookupView
        val initial = flow.enterFunction(body)
        editor.localFunction(body, block, initial, definition)
        val bodyMode = if (mode == WalkMode.SCRIPT) WalkMode.CALLBACKS_ONLY else mode
        Cursor(initial, conditional).visitBlock(block, mode = bodyMode)
    }
}
