package io.xmake.lang.xmake.ide.completion.member

import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery
import io.xmake.lang.xmake.language.XMakeFile

/** Use the typed receiver for PSI lookup even when its alias expands to a longer module path. */
internal object CompletionMemberAccessUnderCaret {

    fun lookupAnchor(
        access: LuaMemberAccessTextRecovery.MemberAccess?,
        place: PsiElement,
        file: XMakeFile?,
    ): PsiElement {
        if (access != null && file != null) {
            receiverAnchor(file, access.receiverEndOffset - 1)?.let { return it }
            receiverAnchor(file, access.receiverStartOffset)?.let { return it }
        }
        return PsiTreeUtil.getParentOfType(place, LuaIdentifier::class.java) ?: place
    }

    /** Match only the text after the separator, excluding the completion placeholder. */
    fun memberPrefix(access: LuaMemberAccessTextRecovery.MemberAccess?, editor: Editor): String? {
        if (access == null) {
            return null
        }
        val document = editor.document
        val prefixStart = (access.receiverEndOffset + 1).coerceAtMost(document.textLength)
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
