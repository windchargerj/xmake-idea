package io.xmake.lang.xmake.ide.completion.context

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.context.TableFields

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

/** The argument list an argument token sits in, and the token's zero-based ordinal among that
 *  list's arguments.
 *  The argument list is the anchor: an argument the user has not closed yet can
 *  make the parser hang it on an enclosing call instead of on the one being typed.
 *  A table the call takes as an argument is no value of that argument once it has
 *  a `key = value` field: its slots are keys, and the key and the value of a field
 *  belong to the field. The body of a callback is code of its own, not the argument
 *  the callback is passed as. */
internal data class ArgumentPosition(
    val args: LuaArgs,
    val ordinal: Int,
)

internal fun argumentPositionAt(token: PsiElement, offset: Int = token.textRange.endOffset): ArgumentPosition? {
    val args = PsiTreeUtil.getParentOfType(token, LuaArgs::class.java, false) ?: return null
    if (TableFields.around(token)?.keyedFields?.isNotEmpty() == true || TableFields.fieldAround(token) != null) {
        return null
    }
    val body = PsiTreeUtil.getParentOfType(token, LuaFunctionBody::class.java, false)
    if (body != null && PsiTreeUtil.isAncestor(args, body, false)) return null
    val arguments = args.arguments
    val own = arguments.indexOfFirst { argument ->
        argument == token ||
            (PsiTreeUtil.isAncestor(argument, token, false) && (token is LuaString || argument.text == token.text))
    }
    // Behind `(` or `,` the caret opens the slot after every argument that ends before it.
    val ordinal = if (own >= 0) own else arguments.count { it.textRange.endOffset <= offset }
    return ArgumentPosition(args = args, ordinal = ordinal)
}
