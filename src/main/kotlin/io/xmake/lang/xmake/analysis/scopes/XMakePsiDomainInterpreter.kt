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
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.calls.CallBindings
import io.xmake.lang.xmake.analysis.calls.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.scopes.ScopeRegions.Cursor
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

/** Traverse description statements, keeping script hooks and local functions isolated. */
internal class XMakePsiDomainInterpreter private constructor(
    private val file: PsiFile,
    private val scopeKinds: Collection<String>,
    private val bindings: DescriptionBindings,
    private val execution: MutableMap<LuaFunctionCall, ApiLookupView>? = null,
) {
    companion object {
        fun interpret(
            file: PsiFile,
            scopeKinds: Collection<String> = emptyList(),
            bindings: DescriptionBindings = file.descriptionBindings(),
        ): PsiScopeSnapshot = collectRegions(file, scopeKinds, bindings).snapshot

        /** Apply the same statement and branch rules to one executing block. Nested named
         *  functions have their own executions. Only inline description bodies run here. */
        fun projectExecution(
            block: LuaBlock,
            bindings: DescriptionBindings,
            entry: ApiLookupView,
        ): Map<LuaFunctionCall, ApiLookupView> {
            val views = mutableMapOf<LuaFunctionCall, ApiLookupView>()
            val file = block.containingFile
            val interpreter = XMakePsiDomainInterpreter(file, projectScopeKinds(file), bindings, views)
            with(interpreter) {
                regions.Cursor(DescriptionScopeFlow.atEntry(entry)).visitChildren(block)
            }
            return views
        }

        fun collectRegions(file: PsiFile, scopeKinds: Collection<String>, bindings: DescriptionBindings): ScopeRegions =
            XMakePsiDomainInterpreter(file, scopeKinds, bindings).build()
    }

    private val regions = ScopeRegions(file, scopeKinds, bindings)

    private fun build(): ScopeRegions {
        val cursor = regions.Cursor()
        PsiTreeUtil.findChildOfType(file, LuaBlock::class.java)?.let { cursor.visitChildren(it) }
        cursor.finish(file.textLength)
        return regions
    }

    private enum class WalkMode { DESCRIPTION, CALLBACKS_ONLY, SCRIPT }

    private fun Cursor.visitChildren(element: PsiElement, mode: WalkMode = WalkMode.DESCRIPTION) {
        for (child in element.children) {
            ProgressManager.checkCanceled()
            when (child) {
                is LuaStatement if mode == WalkMode.DESCRIPTION -> visitStatement(child)
                is LuaFunctionCall -> {
                    if (execution != null && child in bindings.calls) {
                        execution[child] = regions.inputFor(child, flow).lookupView()
                    }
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
        val branch = regions.Cursor(flow, conditional = true)
        branch.visitChildren(element)
        val outcome = branch.flow
        branch.finish(element.textRange.endOffset)
        return outcome
    }

    private fun Cursor.visitDescriptionStatement(statement: LuaStatement) {
        val call = statement.call ?: return visitChildren(statement)
        val targets = bindings[call]
        if (!targets.builtin) return visitChildren(statement)
        if (!targets.lua) return visitBuiltin(statement, call, targets)

        // The same statement can open a scope on one load and be ordinary Lua on another.
        val branch = regions.Cursor(flow, conditional = true)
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
                val entry = ConfigurationEntryCallParser.parse(scope, callee.name, call)
                entry.entryIssueMessage?.let { reportIssue(callee, it) }
                if (!entry.opensScope) return visitChildren(statement)

                enter(statement, flow.configure(entry, range.startOffset))
                visitChildren(statement)
                if (entry.closesScopeOnReturn || targets.closesScope) {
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
                if (targets.closesScope || LuaCallArgumentShapes.argumentKind(call, 1) == LuaCallArgumentKind.FUNCTION) {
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

    private fun Cursor.closeEntry(targets: CallBindings, closed: DescriptionScopeFlow, end: Int) {
        val next = if (targets.keepsScope) flow.join(listOf(flow, closed)) else closed
        moveTo(next, end)
    }

    private fun Cursor.reportUnmatched(callee: LuaIdentifier) {
        reportIssue(callee, "Unmatched '${callee.name}'; current domain is ${flow.describe()}.")
    }

    private fun Cursor.visitFunctionBody(body: LuaFunctionBody, mode: WalkMode) {
        val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
        // Inside a hook, even a call spelled target(...) is ordinary Lua.
        if (mode == WalkMode.SCRIPT) return visitLocalFunction(body, block, WalkMode.CALLBACKS_ONLY)

        val role = XMakeCallbackRoles.of(body, scopeKinds, bindings)
        if (execution != null && role !is XMakeCallbackRole.DescriptionBody) return
        when (role) {
            is XMakeCallbackRole.DescriptionBody -> visitChildren(block, mode)
            is XMakeCallbackRole.ScriptHook -> {
                regions.script(body.textRange, block, flow.scriptView())
                visitChildren(block, WalkMode.SCRIPT)
            }
            is XMakeCallbackRole.PlainFunction -> {
                val bodyMode = if (role.ignoredByEntry) WalkMode.CALLBACKS_ONLY else mode
                visitLocalFunction(body, block, bodyMode)
            }
        }
    }

    private fun Cursor.visitLocalFunction(body: LuaFunctionBody, block: LuaBlock, mode: WalkMode) {
        regions.localFunction(body, block)
        // Keep the definition's namespace. Call sites supply the function's configuration later.
        val local = regions.Cursor(flow.enterFunction(), conditional)
        local.visitChildren(block, mode)
        local.finish(block.textRange.endOffset)
    }
}
