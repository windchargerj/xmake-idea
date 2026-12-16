package io.xmake.lang.xmake.ide.completion.member

import com.intellij.openapi.editor.Editor
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.toMemberAccess

/** Syntax only. A captured range ends just before the separator and still needs PSI verification. */
internal data class MemberAccessSyntax(
    val receiverPath: String,
    val separator: MemberAccess,
    val receiverRange: TextRange? = null,
) {
    // Only the first segment can be an alias. Preserve the rest when expanding it.
    val bindingName = receiverPath.substringBefore('.')
    val qualifierSegments = receiverPath.split('.').drop(1)

    fun expandBinding(modulePath: String): String = modulePath + receiverPath.removePrefix(bindingName)
}

internal object MemberAccessSyntaxDetector {

    fun fromPsi(position: PsiElement): MemberAccessSyntax? =
        position.prevSibling?.let(::adjacentReceiver)
            ?: PsiTreeUtil.prevVisibleLeaf(position)?.let(::receiverBeforeSeparator)
            ?: PsiTreeUtil.getParentOfType(position, LuaFunctionCall::class.java)?.let(::firstAccessInCall)

    fun fromDocument(editor: Editor): MemberAccessSyntax? {
        val access = LuaMemberAccessTextRecovery.detectMemberAccess(
            editor.document.text,
            editor.caretModel.offset
        ) ?: return null
        return MemberAccessSyntax(
            receiverPath = access.receiverPath,
            separator = memberAccess(access.separator.toString()) ?: return null,
            receiverRange = TextRange(access.receiverStartOffset, access.receiverEndOffset)
        )
    }

    private fun memberAccess(separator: String): MemberAccess? =
        separator.toMemberAccess().takeIf { it != MemberAccess.UNKNOWN }

    private fun adjacentReceiver(separator: PsiElement): MemberAccessSyntax? {
        val access = memberAccess(separator.text) ?: return null
        return identifierCandidate(separator.prevSibling, access)
    }

    // A direct PSI identifier is looked up at the completion position.
    private fun identifierCandidate(receiver: PsiElement?, access: MemberAccess): MemberAccessSyntax? {
        if (receiver !is LuaIdentifier) return null
        return MemberAccessSyntax(receiver.text, access)
    }

    // The separator can be nested in the call. Preserve the entire path, including qualifiers.
    private fun receiverBeforeSeparator(separator: PsiElement): MemberAccessSyntax? {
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
        return MemberAccessSyntax(path, access, TextRange(start, end))
    }

    private fun firstAccessInCall(call: LuaFunctionCall): MemberAccessSyntax? {
        val children = call.children
        for ((index, child) in children.withIndex()) {
            val access = memberAccess(child.text) ?: continue
            // Only the first separator belongs to this fallback, even if its receiver is missing.
            return identifierCandidate(children.getOrNull(index - 1), access)
        }
        return null
    }
}
