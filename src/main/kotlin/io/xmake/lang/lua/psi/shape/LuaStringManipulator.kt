package io.xmake.lang.lua.psi.shape

import com.intellij.lang.Language
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.psi.AbstractElementManipulator
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.lua.psi.LuaString

/** Changes the content of a string literal and keeps the quotes or brackets it is written in.
 *  The value of a string is the content the IDE reads back as it is written; a string that
 *  needs an escape for its content, or lacks its closing delimiter, has none and stays as it is. */
class LuaStringManipulator : AbstractElementManipulator<LuaString>() {

    override fun handleContentChange(element: LuaString, range: TextRange, newContent: String): LuaString {
        if (range != valueRange(element)) {
            throw IncorrectOperationException("Only the whole content of ${element.text} can be changed")
        }
        return handleContentChange(element, newContent)
    }

    /** Writes [newContent] between the delimiters as it is. Content that would not read back from
     *  the string as it is written, such as the quote the string is written in or a backslash,
     *  is refused. */
    override fun handleContentChange(element: LuaString, newContent: String): LuaString =
        withContent(element, newContent)?.let { element.replace(it) as LuaString }
            ?: throw IncorrectOperationException("'$newContent' cannot replace the content of ${element.text} as it is written")

    override fun getRangeInElement(element: LuaString): TextRange = valueRange(element) ?: TextRange.EMPTY_RANGE

    /** Whether [content] can take the place of the content of every string in [strings]. */
    fun holdsAsIs(strings: List<LuaString>, content: String): Boolean = strings.all { withContent(it, content) != null }

    /** The content the IDE reads back as it is written; null when the string has none. */
    private fun valueRange(element: LuaString): TextRange? = LuaStaticStringLiterals.exactUnescapedStaticContentRange(element)

    /** [element] with [content] in the place of its own content; null unless the new string reads
     *  [content] back as it is written. */
    private fun withContent(element: LuaString, content: String): LuaString? {
        val value = valueRange(element) ?: return null
        val text = element.text
        val rewritten = text.substring(0, value.startOffset) + content + text.substring(value.endOffset)
        val created = literal(element.project, element.language, rewritten) ?: return null
        return created.takeIf { LuaStaticStringLiterals.exactUnescapedStaticContentText(it) == content }
    }

    /** [text] parsed as a string literal of [language]. */
    private fun literal(project: Project, language: Language, text: String): LuaString? {
        val file = PsiFileFactory.getInstance(project).createFileFromText("xmake.lua", language, "local s = $text")
        return PsiTreeUtil.findChildOfType(file, LuaString::class.java)?.takeIf { it.text == text }
    }
}
