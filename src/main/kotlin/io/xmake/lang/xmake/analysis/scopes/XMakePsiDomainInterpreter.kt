package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.location.semanticFileIdentity
import io.xmake.lang.xmake.analysis.scopes.ScopeRegions.Cursor
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

/** Traverse description statements, keeping script hooks and local functions isolated. */
internal class XMakePsiDomainInterpreter private constructor(
    private val file: PsiFile,
    private val scopeKinds: Collection<String>,
) {
    companion object {
        fun interpret(file: PsiFile, scopeKinds: Collection<String> = emptyList()): PsiScopeSnapshot =
            XMakePsiDomainInterpreter(file, scopeKinds).build()
    }

    private val regions = ScopeRegions(file.semanticFileIdentity(), file.textLength)
    private val localFunctions = mutableListOf<LuaFunctionBody>()

    private fun build(): PsiScopeSnapshot {
        val cursor = regions.Cursor()
        PsiTreeUtil.findChildOfType(file, LuaBlock::class.java)?.let { cursor.visitChildren(it) }
        cursor.finish(file.textLength)
        return regions.snapshot(localFunctions, scopeKinds)
    }

    private enum class WalkMode { DESCRIPTION, CALLBACKS_ONLY, SCRIPT }

    private fun Cursor.visitChildren(element: PsiElement, mode: WalkMode = WalkMode.DESCRIPTION) {
        for (child in element.children) {
            ProgressManager.checkCanceled()
            when (child) {
                is LuaStatement if mode == WalkMode.DESCRIPTION -> visitStatement(child)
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
                    for (branch in branches.branches) {
                        if (branch.verdict == LuaLiteralBranches.Verdict.MAYBE) add(visitPossibleBranch(branch.block))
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
        val call = statement.call?.takeIf { it.isXMakeCallCandidate() }
        val callee = call?.calledFunction ?: return visitChildren(statement)
        val range = statement.textRange
        when (val scope = DescriptionScopeCallClassifier.classify(callee.name, scopeKinds)) {
            is DescriptionScopeCall.ConfigurationEntry -> {
                val entry = ConfigurationEntryCallParser.parse(scope, callee.name, call)
                entry.entryIssueMessage?.let { reportIssue(callee, it) }
                if (!entry.opensScope) return visitChildren(statement)

                moveTo(flow.configure(entry, range.startOffset), range.startOffset)
                visitChildren(statement)
                if (entry.closesScopeOnReturn) moveTo(flow.clearConfiguration(), range.endOffset)
            }

            is DescriptionScopeCall.ConfigurationEnd -> {
                visitChildren(statement)
                if (!flow.canClose(scope.scopeKind)) reportUnmatched(callee)
                // Even a mismatched end clears the active configuration.
                moveTo(flow.clearConfiguration(), range.endOffset)
            }

            DescriptionScopeCall.NamespaceEntry -> {
                val name = DomainRegionCalls.declaredName(call)
                moveTo(flow.enterNamespace(name, range.startOffset), range.startOffset)
                val hasBody = LuaCallArgumentShapes.argumentKind(call, 1) == LuaCallArgumentKind.FUNCTION
                visitChildren(statement)
                if (hasBody) moveTo(flow.leaveNamespace(opening = range.startOffset), range.endOffset)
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

    private fun Cursor.reportUnmatched(callee: LuaIdentifier) {
        reportIssue(callee, "Unmatched '${callee.name}'; current domain is ${flow.describe()}.")
    }

    private fun Cursor.visitFunctionBody(body: LuaFunctionBody, mode: WalkMode) {
        val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
        // Inside a hook, even a call spelled target(...) is ordinary Lua.
        if (mode == WalkMode.SCRIPT) return visitLocalFunction(body, block, WalkMode.CALLBACKS_ONLY)

        when (val role = XMakeCallbackRoles.of(body, scopeKinds)) {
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
        regions.script(body.textRange, block)
        localFunctions += body
        // Keep the definition's namespace. Call sites supply the function's configuration later.
        val local = regions.Cursor(flow.enterFunction(), conditional)
        local.visitChildren(block, mode)
        local.finish(block.textRange.endOffset)
    }
}
