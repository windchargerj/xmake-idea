package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery

internal data class LuaMemberAccess(
    val receiver: LuaIdentifier,
    val separator: String
)

internal data class LuaIncompleteMemberAccess(
    val receiverPath: String,
    val receiver: LuaIdentifier?,
    val separator: String,
    val receiverEndOffset: Int
)

internal object LuaMemberAccessDetector {
    private val LINE_BREAKS = charArrayOf('\n', '\r')

    fun findDirectMemberAccess(element: LuaIdentifier): LuaMemberAccess? {
        val functionCall = PsiTreeUtil.getParentOfType(element, LuaFunctionCall::class.java) ?: return null
        val (receiver, separator) = PsiTreeUtil.findChildrenOfType(functionCall, LuaIdentifier::class.java)
            .asSequence()
            .filter { it.parent === functionCall && it.textOffset < element.textOffset }
            .sortedByDescending { it.textOffset }
            .firstNotNullOfOrNull { candidate ->
                LuaCallChainDetector.directMemberSeparator(candidate, element, functionCall)
                    ?.let { separator -> candidate to separator }
            }
            ?: return null

        return LuaMemberAccess(receiver, separator)
    }

    fun findIncompleteMemberAccess(element: LuaIdentifier): LuaIncompleteMemberAccess? {
        val file = element.containingFile ?: return null
        val fileText = file.text
        // Heuristic boundary: completion/typing PSI can be incomplete, so recover the receiver from text.
        val access = LuaMemberAccessTextRecovery.detectMemberAccess(
            text = fileText,
            caretOffset = element.textRange.endOffset
        ) ?: return null

        val memberStartOffset = access.receiverEndOffset + 1
        if (element.textRange.startOffset != memberStartOffset) {
            return null
        }

        if (!isStandaloneLineMemberAccess(fileText, access.receiverStartOffset, element.textRange.endOffset)) {
            return null
        }

        val separatorOffset = access.receiverEndOffset
        val receiverLeaf = file.findElementAt((separatorOffset - 1).coerceAtLeast(0))
        val receiver = receiverLeaf?.let { leaf ->
            PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false) ?: leaf as? LuaIdentifier
        }?.takeIf { it.textRange.endOffset <= separatorOffset }

        return LuaIncompleteMemberAccess(
            receiverPath = access.receiverPath,
            receiver = receiver,
            separator = access.separator.toString(),
            receiverEndOffset = access.receiverEndOffset
        )
    }

    private fun isStandaloneLineMemberAccess(
        text: String,
        receiverStartOffset: Int,
        memberEndOffset: Int
    ): Boolean {
        val lineStart = findLineStart(text, receiverStartOffset)
        if (text.substring(lineStart, receiverStartOffset).isNotBlank()) {
            return false
        }

        val lineEnd = findLineEnd(text, memberEndOffset)
        val trailing = text.substring(memberEndOffset, lineEnd).trimStart()
        return trailing.isEmpty() || trailing.startsWith("--")
    }

    private fun findLineStart(text: String, offset: Int): Int {
        val clampedOffset = offset.coerceIn(0, text.length)
        return text.lastIndexOfAny(LINE_BREAKS, startIndex = clampedOffset - 1) + 1
    }

    private fun findLineEnd(text: String, offset: Int): Int {
        val clampedOffset = offset.coerceIn(0, text.length)
        return text.indexOfAny(LINE_BREAKS, startIndex = clampedOffset)
            .takeIf { it >= 0 }
            ?: text.length
    }
}
