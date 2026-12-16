package io.xmake.lang.xmake.ide.completion.context

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals

/** The argument token the completion caret is in, with the text typed before
 *  the caret: the content of a string literal, the bare name standing for a
 *  value (`set_kind(bin<caret>)`), or nothing yet (`set_kind(<caret>)`). */
internal data class ArgumentTokenAtCaret(
    val node: PsiElement,
    val prefix: String,
    val literal: Boolean,
) {
    companion object {

        fun resolve(file: PsiFile, offset: Int): ArgumentTokenAtCaret? {
            val underCaret = LuaPsiVisibleLeaves.atOffset(file, offset) ?: return null
            return resolve(file, offset, underCaret)
        }

        fun resolve(file: PsiFile, offset: Int, underCaret: PsiElement): ArgumentTokenAtCaret? {
            PsiTreeUtil.getParentOfType(underCaret, LuaString::class.java, false)?.let { string ->
                val content = LuaStaticStringLiterals.contentRange(string) ?: return null
                if (offset < content.startOffset || offset > content.endOffset) return null
                return ArgumentTokenAtCaret(string, file.text.substring(content.startOffset, offset), literal = true)
            }

            // `findElementAt` answers the leaf after the caret, so a name the caret
            // sits right behind is the leaf before it, touching the caret.
            val behind = underCaret.textRange.startOffset >= offset
            val name = (if (behind) PsiTreeUtil.prevVisibleLeaf(underCaret) else underCaret) as? LuaIdentifier
            if (name != null && name.textRange.endOffset >= offset) {
                return ArgumentTokenAtCaret(name, file.text.substring(name.textRange.startOffset, offset), literal = false)
            }

            val opener = sequenceOf(underCaret, PsiTreeUtil.prevVisibleLeaf(underCaret))
                .filterNotNull()
                .firstOrNull { leaf ->
                    leaf.text in ARGUMENT_OPENERS &&
                        leaf.textRange.endOffset <= offset &&
                        file.text.substring(leaf.textRange.endOffset, offset).isBlank()
                }
                ?: return null
            return ArgumentTokenAtCaret(opener, "", literal = false)
        }

        private val ARGUMENT_OPENERS = setOf("(", ",")
    }
}

/** A string in an array belongs to the argument containing the array. Behind a comma
 *  or opening parenthesis the new slot follows all arguments ending before the caret. */
internal fun LuaArgs.ordinalAt(token: PsiElement, offset: Int): Int {
    val arguments = arguments
    val own = arguments.indexOfFirst { argument ->
        argument == token ||
            (PsiTreeUtil.isAncestor(argument, token, false) && (token is LuaString || argument.text == token.text))
    }
    return if (own >= 0) own else arguments.count { it.textRange.endOffset <= offset }
}
