package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles

/** The role of one name in a call. A single LuaFunctionCall can contain several invocations. */
internal sealed interface LuaCallSyntax {
    data object PlainCall : LuaCallSyntax

    /** A call result, index or other expression has no static receiver path. */
    data class MemberCall(val separator: String, val receiver: LuaReceiverPath?) : LuaCallSyntax

    data object ReceiverRoot : LuaCallSyntax
    data object Qualifier : LuaCallSyntax
    data object None : LuaCallSyntax
}

internal data class LuaReceiverPath(val root: LuaIdentifier, val path: String)

internal object LuaCallSyntaxAnalyzer {
    fun classify(identifier: LuaIdentifier): LuaCallSyntax {
        if (identifier.parent !is LuaFunctionCall) return LuaCallSyntax.None

        val next = PsiTreeUtil.skipWhitespacesAndCommentsForward(identifier)
        val previous = PsiTreeUtil.skipWhitespacesAndCommentsBackward(identifier)
        if (next !is LuaArgs) {
            return when (next?.text) {
                ".", ":", "[" -> if (previous == null) LuaCallSyntax.ReceiverRoot else LuaCallSyntax.Qualifier
                else -> LuaCallSyntax.None
            }
        }
        // Recovery may have inserted an empty argument group after a colon name.
        val opening = next.firstChild
        if (opening == null || opening is PsiErrorElement || next.calledFunction !== identifier) {
            return LuaCallSyntax.None
        }
        if (previous == null) {
            // An invalid prefix can leave the separator outside this call's PSI.
            return if (LuaIdentifierRoles.isMemberName(identifier)) LuaCallSyntax.None else LuaCallSyntax.PlainCall
        }
        if (!previous.textMatches(".") && !previous.textMatches(":")) return LuaCallSyntax.None
        return LuaCallSyntax.MemberCall(previous.text, receiverBefore(previous))
    }

    /** Walk only the dotted names immediately before this invocation, never across args or an index. */
    private fun receiverBefore(separator: PsiElement): LuaReceiverPath? {
        var root = PsiTreeUtil.skipWhitespacesAndCommentsBackward(separator) as? LuaIdentifier ?: return null
        var previous = PsiTreeUtil.skipWhitespacesAndCommentsBackward(root) ?: return LuaReceiverPath(root, root.name)
        val names = mutableListOf(root.name)
        while (true) {
            if (!previous.textMatches(".")) return null
            root = PsiTreeUtil.skipWhitespacesAndCommentsBackward(previous) as? LuaIdentifier ?: return null
            names += root.name
            previous = PsiTreeUtil.skipWhitespacesAndCommentsBackward(root) ?: break
        }
        return LuaReceiverPath(root, names.asReversed().joinToString("."))
    }
}
