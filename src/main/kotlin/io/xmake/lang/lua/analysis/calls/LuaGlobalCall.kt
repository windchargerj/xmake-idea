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
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes

/** Whether a call refers directly to a global name, regardless of whether that global exists. */
internal sealed interface LuaGlobalCall {
    data class Direct(val name: String) : LuaGlobalCall

    /** A member access, a chained call, or a name bound in the local scope. */
    data object Excluded : LuaGlobalCall

    /** Incomplete or invalid PSI leaves the target uncertain. */
    data object Unknown : LuaGlobalCall
}

@RequiresReadLock
internal fun LuaFunctionCall.isDirectGlobalCall(): Boolean =
    classifyGlobalCall(this) is LuaGlobalCall.Direct

@RequiresReadLock
internal fun LuaFunctionCall.isDirectGlobalCall(names: Set<String>): Boolean {
    val name = calleeName ?: return false
    return name in names && isDirectGlobalCall()
}

@RequiresReadLock
internal fun classifyGlobalCall(call: LuaFunctionCall): LuaGlobalCall {
    ApplicationManager.getApplication().assertReadAccessAllowed()
    ProgressManager.checkCanceled()

    val (callee, file) = liveCallOf(call) ?: return LuaGlobalCall.Unknown
    val argumentLists = ownArgumentListsOf(call)
    val args = argumentLists.firstOrNull() ?: return LuaGlobalCall.Unknown
    // An incomplete callback can spill into sibling argument lists. Only a stable
    // first list lets us distinguish a call chain from that recovery.
    val firstListStable = LuaCallArgumentShapes.hasStableArgumentList(args)
    if (argumentLists.size > 1) {
        if (argumentLists.all(LuaCallArgumentShapes::hasStableArgumentList)) {
            return LuaGlobalCall.Excluded
        }
        if (firstListStable) return LuaGlobalCall.Unknown
    }

    if (hasRecoveryOutsideArguments(recoveryBoundaryOf(call), argumentLists)) {
        return LuaGlobalCall.Unknown
    }
    when (LuaPsiVisibleLeaves.nextWithin(call, file)?.text) {
        "(" -> return LuaGlobalCall.Excluded
        ".", ":", "[" -> return LuaGlobalCall.Unknown
    }

    val prefix = visibleLeavesBefore(call, args)
    if (prefix.singleOrNull() !== callee) {
        val memberAccess = prefix.drop(1).any { it.text == "." || it.text == ":" || it.text == "[" }
        return if (memberAccess) LuaGlobalCall.Excluded else LuaGlobalCall.Unknown
    }
    if (firstListStable && LuaPsiVisibleLeaves.nextWithin(args, call) != null) {
        return LuaGlobalCall.Unknown
    }

    val name = callee.name
    if (name.isEmpty() || hasRecoveryBefore(file, callee)) return LuaGlobalCall.Unknown
    if (LuaLexicalNameResolver.hasVisibleLexicalDeclaration(callee, name)) return LuaGlobalCall.Excluded
    return LuaGlobalCall.Direct(name)
}

private data class LiveCall(val callee: LuaIdentifier, val file: PsiFile)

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

private fun ownArgumentListsOf(call: LuaFunctionCall): List<LuaArgs> =
    PsiTreeUtil.findChildrenOfType(call, LuaArgs::class.java)
        .filter { it.parent === call }
        .sortedBy { it.textOffset }

private fun recoveryBoundaryOf(call: LuaFunctionCall): PsiElement =
    PsiTreeUtil.getParentOfType(
        call,
        LuaExpression::class.java,
        LuaStatement::class.java,
    ) ?: call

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

private fun hasRecoveryOutsideArguments(scope: PsiElement, args: List<LuaArgs>): Boolean =
    !PsiTreeUtil.processElements(scope) { element ->
        ProgressManager.checkCanceled()
        element !is PsiErrorElement || args.any { PsiTreeUtil.isAncestor(it, element, false) }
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
