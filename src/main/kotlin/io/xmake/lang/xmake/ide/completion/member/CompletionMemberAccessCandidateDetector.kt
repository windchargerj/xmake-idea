package io.xmake.lang.xmake.ide.completion.member

import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.toMemberAccess

/** Syntax only. A captured range ends just before the separator and still needs PSI verification. */
internal data class CompletionMemberAccessCandidate(
    val receiverPath: String,
    val memberAccess: MemberAccess,
    val receiverStartOffset: Int? = null,
    val receiverEndOffset: Int? = null
)

internal object CompletionMemberAccessCandidateDetector {

    fun detect(
        position: PsiElement,
        editor: Editor? = null
    ): CompletionMemberAccessCandidate? {
        // A just-typed separator may be missing from the completion PSI.
        return editor?.let(::recoverFromDocument)
            ?: position.prevSibling?.let(::adjacentReceiver)
            ?: PsiTreeUtil.prevVisibleLeaf(position)?.let(::receiverBeforeSeparator)
            ?: PsiTreeUtil.getParentOfType(position, LuaFunctionCall::class.java)?.let(::firstAccessInCall)
    }

    private fun recoverFromDocument(editor: Editor): CompletionMemberAccessCandidate? {
        val access = LuaMemberAccessTextRecovery.detectMemberAccess(
            editor.document.text,
            editor.caretModel.offset
        ) ?: return null
        return CompletionMemberAccessCandidate(
            receiverPath = access.receiverPath,
            memberAccess = memberAccess(access.separator.toString()) ?: return null,
            receiverStartOffset = access.receiverStartOffset,
            receiverEndOffset = access.receiverEndOffset
        )
    }

    private fun memberAccess(separator: String): MemberAccess? =
        separator.toMemberAccess().takeIf { it != MemberAccess.UNKNOWN }

    private fun adjacentReceiver(separator: PsiElement): CompletionMemberAccessCandidate? {
        val access = memberAccess(separator.text) ?: return null
        return identifierCandidate(separator.prevSibling, access)
    }

    // A direct PSI identifier is looked up at the completion position.
    private fun identifierCandidate(receiver: PsiElement?, access: MemberAccess): CompletionMemberAccessCandidate? {
        if (receiver !is LuaIdentifier) return null
        return CompletionMemberAccessCandidate(receiver.text, access)
    }

    // The separator can be nested in the call. Preserve the entire path, including qualifiers.
    private fun receiverBeforeSeparator(separator: PsiElement): CompletionMemberAccessCandidate? {
        val access = memberAccess(separator.text) ?: return null
        val call = PsiTreeUtil.getParentOfType(separator, LuaFunctionCall::class.java) ?: return null
        val end = separator.textRange.startOffset
        val first = PsiTreeUtil.findChildrenOfType(call, LuaIdentifier::class.java)
            .asSequence()
            .filter { it.textRange.endOffset <= end }
            .minByOrNull { it.textOffset } ?: return null
        val start = first.textRange.startOffset
        val fileText = call.containingFile?.text ?: return null
        val path = fileText.substring(start, end).trim()
        if (path.isBlank()) return null
        return CompletionMemberAccessCandidate(path, access, start, end)
    }

    private fun firstAccessInCall(call: LuaFunctionCall): CompletionMemberAccessCandidate? {
        val children = call.children
        for ((index, child) in children.withIndex()) {
            val access = memberAccess(child.text) ?: continue
            // Only the first separator belongs to this fallback, even if its receiver is missing.
            return identifierCandidate(children.getOrNull(index - 1), access)
        }
        return null
    }
}
