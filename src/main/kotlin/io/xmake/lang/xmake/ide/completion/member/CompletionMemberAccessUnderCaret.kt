package io.xmake.lang.xmake.ide.completion.member

import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery
import io.xmake.lang.xmake.language.XMakeFile

/** What the member completion reads under the caret, recovered from the access the live
 *  document holds: where the lookup anchors, and the prefix the platform matches against. */
internal object CompletionMemberAccessUnderCaret {

    /** The receiver the lookup anchors on; the identifier at the place stands in where the
     *  access says nothing. */
    fun lookupAnchor(
        access: LuaMemberAccessTextRecovery.MemberAccess?,
        place: PsiElement,
        file: XMakeFile?,
    ): PsiElement {
        val fallback = PsiTreeUtil.getParentOfType(place, LuaIdentifier::class.java) ?: place
        if (access == null || file == null) {
            return fallback
        }
        return receiverAnchor(file, access.receiverEndOffset - 1)
            ?: receiverAnchor(file, access.receiverStartOffset)
            ?: fallback
    }

    /** The text typed after the separator: what the platform matches the members against. */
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
