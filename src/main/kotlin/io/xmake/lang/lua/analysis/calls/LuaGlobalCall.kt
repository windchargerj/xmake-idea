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

    val file = liveFileOf(call) ?: return LuaGlobalCall.Unknown
    val argumentLists = call.argumentLists
    val args = argumentLists.firstOrNull() ?: return LuaGlobalCall.Unknown
    // An incomplete callback can spill into sibling argument lists. Only a stable
    // first list lets us distinguish a call chain from that recovery.
    val firstListStable = LuaCallArgumentShapes.hasStableArgumentList(args)
    if (firstListStable && argumentLists.size > 1) {
        return if (argumentLists.drop(1).all(LuaCallArgumentShapes::hasStableArgumentList)) {
            LuaGlobalCall.Excluded
        } else {
            LuaGlobalCall.Unknown
        }
    }

    if (hasRecoveryOutsideArguments(recoveryBoundaryOf(call), argumentLists)) {
        return LuaGlobalCall.Unknown
    }
    when (LuaPsiVisibleLeaves.nextWithin(call, file)?.text) {
        "(" -> return LuaGlobalCall.Excluded
        ".", ":", "[" -> return LuaGlobalCall.Unknown
    }

    // An indexed value is a member access. A parenthesized or missing target is uncertain.
    val callee = args.calledFunction ?: return when (PsiTreeUtil.skipWhitespacesAndCommentsBackward(args)?.text) {
        "]" -> LuaGlobalCall.Excluded
        else -> LuaGlobalCall.Unknown
    }
    if (!callee.isValid || callee.containingFile !== file || callee.project !== file.project) {
        return LuaGlobalCall.Unknown
    }
    when (PsiTreeUtil.skipWhitespacesAndCommentsBackward(callee)?.text) {
        ".", ":" -> return LuaGlobalCall.Excluded
        null -> Unit
        else -> return LuaGlobalCall.Unknown
    }
    if (firstListStable && LuaPsiVisibleLeaves.nextWithin(args, call) != null) {
        return LuaGlobalCall.Unknown
    }

    val name = callee.name
    if (name.isEmpty() || hasRecoveryBefore(file, callee)) return LuaGlobalCall.Unknown
    if (LuaLexicalNameResolver.hasVisibleLexicalDeclaration(callee, name)) return LuaGlobalCall.Excluded
    return LuaGlobalCall.Direct(name)
}

private fun liveFileOf(call: LuaFunctionCall): PsiFile? {
    if (!call.isValid) return null
    val project = call.project
    if (project.isDisposed) return null
    return call.containingFile?.takeIf { it.isValid && it.project === project }
}

private fun recoveryBoundaryOf(call: LuaFunctionCall): PsiElement =
    PsiTreeUtil.getParentOfType(
        call,
        LuaExpression::class.java,
        LuaStatement::class.java,
    ) ?: call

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
