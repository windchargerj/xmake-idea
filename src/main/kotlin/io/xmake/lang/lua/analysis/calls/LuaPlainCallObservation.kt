package io.xmake.lang.lua.analysis.calls

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement

internal sealed interface LuaPlainCallObservation {
    data class PlainUnshadowed(val name: String) : LuaPlainCallObservation

    data object ProvenNonPlainOrShadowed : LuaPlainCallObservation

    data object Indeterminate : LuaPlainCallObservation
}

internal object LuaPlainCallObserver {

    /** The call, live in a live file of its own project, with its callee; null where any
     *  of them is not. */
    private data class LiveCall(val callee: LuaIdentifier, val file: PsiFile)

    @RequiresReadLock
    fun observe(call: LuaFunctionCall): LuaPlainCallObservation {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()

        val live = liveCallOf(call) ?: return LuaPlainCallObservation.Indeterminate
        val argumentLists = ownArgumentListsOf(call)
        if (argumentLists.size > 1) {
            // A call with several argument lists of its own is a call chain.
            return LuaPlainCallObservation.ProvenNonPlainOrShadowed
        }
        val args = argumentLists.singleOrNull() ?: return LuaPlainCallObservation.Indeterminate

        if (hasRecoveryOutsideArguments(recoveryBoundaryOf(call), argumentLists)) {
            return LuaPlainCallObservation.Indeterminate
        }
        when (LuaPsiVisibleLeaves.nextWithin(call, live.file)?.text) {
            "(" -> return LuaPlainCallObservation.ProvenNonPlainOrShadowed
            ".", ":", "[" -> return LuaPlainCallObservation.Indeterminate
        }
        prefixLeavesObservation(call, live.callee, args)?.let { return it }
        if (LuaPsiVisibleLeaves.nextWithin(args, call) != null) {
            return LuaPlainCallObservation.Indeterminate
        }

        return calleeNameObservation(live.callee, live.file)
    }

    private fun liveCallOf(call: LuaFunctionCall): LiveCall? {
        if (!call.isValid) {
            return null
        }
        val project = call.project
        if (project.isDisposed) {
            return null
        }
        val file = call.containingFile ?: return null
        if (!file.isValid || file.project !== project) {
            return null
        }

        val callee = call.calledFunction
            ?.takeIf { it.isValid && it.project === project && it.containingFile === file }
            ?: return null
        return LiveCall(callee, file)
    }

    /** The argument lists the call itself takes, in file order; an argument list of a call
     *  nested inside belongs to that inner call. */
    private fun ownArgumentListsOf(call: LuaFunctionCall): List<LuaArgs> =
        PsiTreeUtil.findChildrenOfType(call, LuaArgs::class.java)
            .filter { it.parent === call }
            .sortedBy { it.textOffset }

    /** The expression the call sits in, up to its statement: recovery inside it, but
     *  outside the arguments, blurs what the call is. */
    private fun recoveryBoundaryOf(call: LuaFunctionCall): PsiElement =
        PsiTreeUtil.getParentOfType(
            call,
            LuaExpression::class.java,
            LuaStatement::class.java,
        ) ?: call

    /** What the leaves before the arguments say: a second one proves the callee is reached
     *  through a qualification or a member access; leaves that do not name the callee alone
     *  leave the answer open. Null where the callee is reached by name alone. */
    private fun prefixLeavesObservation(
        call: LuaFunctionCall,
        callee: LuaIdentifier,
        args: LuaArgs,
    ): LuaPlainCallObservation? {
        val prefix = visibleLeavesBefore(call, args)
        if (prefix.size == 1 && prefix.single() === callee) {
            return null
        }
        val qualifiedOrMember = prefix.drop(1).any { it.text == "." || it.text == ":" || it.text == "[" }
        return if (qualifiedOrMember) {
            LuaPlainCallObservation.ProvenNonPlainOrShadowed
        } else {
            LuaPlainCallObservation.Indeterminate
        }
    }

    /** The answer the callee's name gives: nothing without a name or with recovery before
     *  it, proven shadowed where a visible lexical declaration names it first, plain where
     *  nothing stands between the call and its name. */
    private fun calleeNameObservation(callee: LuaIdentifier, file: PsiElement): LuaPlainCallObservation {
        val name = callee.name
        if (name.isEmpty()) {
            return LuaPlainCallObservation.Indeterminate
        }
        if (hasRecoveryBefore(file, callee)) {
            return LuaPlainCallObservation.Indeterminate
        }
        if (LuaLexicalNameResolver.hasVisibleLexicalDeclaration(
                place = callee,
                name = name,
                beforeOffset = callee.textOffset,
            )
        ) {
            return LuaPlainCallObservation.ProvenNonPlainOrShadowed
        }

        return LuaPlainCallObservation.PlainUnshadowed(name)
    }

    private fun visibleLeavesBefore(call: LuaFunctionCall, boundary: LuaArgs): List<PsiElement> {
        val result = mutableListOf<PsiElement>()
        var leaf = LuaPsiVisibleLeaves.firstWithin(call)
        while (leaf != null && leaf.textRange.startOffset < boundary.textRange.startOffset) {
            ProgressManager.checkCanceled()
            result += leaf
            leaf = LuaPsiVisibleLeaves.nextWithin(leaf, call)
        }
        return result
    }

    private fun hasRecoveryOutsideArguments(scope: PsiElement, args: List<LuaArgs>): Boolean {
        var found = false
        PsiTreeUtil.processElements(scope) { element ->
            ProgressManager.checkCanceled()
            if (element is PsiErrorElement && args.none { PsiTreeUtil.isAncestor(it, element, false) }) {
                found = true
                false
            } else {
                true
            }
        }
        return found
    }

    private fun hasRecoveryBefore(file: PsiElement, callee: LuaIdentifier): Boolean {
        var found = false
        PsiTreeUtil.processElements(file) { element ->
            ProgressManager.checkCanceled()
            when {
                element.textRange.startOffset >= callee.textOffset -> false
                element is PsiErrorElement -> {
                    found = true
                    false
                }
                else -> true
            }
        }
        return found
    }
}
