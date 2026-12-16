package io.xmake.lang.xmake.ide.completion.member

import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.language.XMakeFile

/** Use the typed receiver for PSI lookup even when its alias expands to a longer module path. */
internal object CompletionMemberAccessUnderCaret {

    fun lookupAnchor(
        access: MemberAccessSyntax?,
        place: PsiElement,
        file: XMakeFile?,
    ): PsiElement {
        val range = access?.receiverRange
        if (range != null && file != null) {
            receiverAnchor(file, range.endOffset - 1)?.let { return it }
            receiverAnchor(file, range.startOffset)?.let { return it }
        }
        return PsiTreeUtil.getParentOfType(place, LuaIdentifier::class.java) ?: place
    }

    /** Match only the text after the separator, excluding the completion placeholder. */
    fun memberPrefix(access: MemberAccessSyntax?, editor: Editor): String {
        val range = access?.receiverRange ?: return ""
        val document = editor.document
        val prefixStart = (range.endOffset + 1).coerceAtMost(document.textLength)
        val prefixEnd = editor.caretModel.offset.coerceAtLeast(prefixStart)
        return document.text.substring(prefixStart, prefixEnd).substringBefore("IntellijIdeaRulezzz")
    }

    private fun receiverAnchor(file: XMakeFile, offset: Int): PsiElement? {
        if (file.textLength <= 0) {
            return null
        }
        val leaf = file.findElementAt(offset.coerceIn(0, file.textLength - 1)) ?: return null
        return PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java) ?: leaf
    }
}
