package io.xmake.lang.xmake.ide.completion.member

import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.toMemberAccess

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
        return editor?.let(::detectEditorCandidate) ?: detectPsiCandidate(position)
    }

    private fun memberAccess(separator: String): MemberAccess? =
        separator.toMemberAccess().takeIf { it != MemberAccess.UNKNOWN }

    private fun detectEditorCandidate(editor: Editor): CompletionMemberAccessCandidate? {
        // Heuristic boundary: completion can see the live document before PSI is fully reparsed.
        val access =
            LuaMemberAccessTextRecovery.detectMemberAccess(editor.document.text, editor.caretModel.offset) ?: return null
        val accessKind = memberAccess(access.separator.toString()) ?: return null
        return CompletionMemberAccessCandidate(
            receiverPath = access.receiverPath,
            memberAccess = accessKind,
            receiverStartOffset = access.receiverStartOffset,
            receiverEndOffset = access.receiverEndOffset
        )
    }

    private fun detectPsiCandidate(position: PsiElement): CompletionMemberAccessCandidate? {
        val prevSibling = position.prevSibling
        val previousSiblingAccess = prevSibling?.text?.let(::memberAccess)
        if (prevSibling != null && previousSiblingAccess != null) {
            val receiverIdentifier = prevSibling.prevSibling as? LuaIdentifier
            if (receiverIdentifier != null) {
                return CompletionMemberAccessCandidate(
                    receiverPath = receiverIdentifier.text,
                    memberAccess = previousSiblingAccess
                )
            }
        }

        val previousLeaf = PsiTreeUtil.prevVisibleLeaf(position)
        if (previousLeaf?.text?.let(::memberAccess) != null) {
            buildPsiCandidateFromSeparator(previousLeaf)?.let { return it }
        }

        val functionCall = PsiTreeUtil.getParentOfType(position, LuaFunctionCall::class.java) ?: return null
        val children = functionCall.children
        val separatorIndex = children.indexOfFirst { memberAccess(it.text) != null }
        if (separatorIndex <= 0) {
            return null
        }
        val receiverIdentifier = children.getOrNull(separatorIndex - 1) as? LuaIdentifier ?: return null
        val accessKind = memberAccess(children[separatorIndex].text) ?: return null
        return CompletionMemberAccessCandidate(
            receiverPath = receiverIdentifier.text,
            memberAccess = accessKind
        )
    }

    private fun buildPsiCandidateFromSeparator(separatorLeaf: PsiElement): CompletionMemberAccessCandidate? {
        val accessKind = memberAccess(separatorLeaf.text) ?: return null
        val functionCall = PsiTreeUtil.getParentOfType(separatorLeaf, LuaFunctionCall::class.java) ?: return null
        val separatorStart = separatorLeaf.textRange.startOffset
        val identifiers = PsiTreeUtil.findChildrenOfType(functionCall, LuaIdentifier::class.java)
            .asSequence()
            .filter { it.textRange.endOffset <= separatorStart }
            .sortedBy { it.textOffset }
            .toList()
        val receiverIdentifier = identifiers.lastOrNull() ?: return null
        val receiverStartOffset =
            identifiers.firstOrNull()?.textRange?.startOffset ?: receiverIdentifier.textRange.startOffset
        val fileText = functionCall.containingFile?.text ?: return null
        val receiverPath = fileText.substring(receiverStartOffset, separatorStart).trim()
        if (receiverPath.isBlank()) {
            return null
        }
        return CompletionMemberAccessCandidate(
            receiverPath = receiverPath,
            memberAccess = accessKind,
            receiverStartOffset = receiverStartOffset,
            receiverEndOffset = separatorStart
        )
    }
}
