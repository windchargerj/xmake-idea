package io.xmake.lang.lua.editor.typing

import com.intellij.application.options.CodeStyle
import com.intellij.codeInsight.CodeInsightSettings
import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegate
import com.intellij.lang.ASTNode
import com.intellij.lang.Language
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.actionSystem.EditorActionHandler
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.TokenType
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.parser.luaTokenSet
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaStatement
import org.antlr.intellij.adaptor.lexer.PSIElementTypeFactory

/**
 * @param language the language the handler is registered for.
 * @param isForeignBlockOpener a statement that opens a block the Lua grammar does not know, an
 *   xmake scope-opening call for instance. Its body is indented like the body of a Lua block.
 */
class LuaEnterBetweenBlockDelimitersHandler(
    private val language: Language,
    private val isForeignBlockOpener: (LuaStatement) -> Boolean = { false },
) : EnterHandlerDelegate {

    override fun preprocessEnter(
        file: PsiFile,
        editor: Editor,
        caretOffset: Ref<Int>,
        caretAdvance: Ref<Int>,
        dataContext: DataContext,
        originalHandler: EditorActionHandler?
    ): EnterHandlerDelegate.Result {
        if (!file.language.isKindOf(language) ||
            !CodeInsightSettings.getInstance().SMART_INDENT_ON_ENTER
        ) {
            return EnterHandlerDelegate.Result.Continue
        }

        val document = editor.document
        val psiDocumentManager = PsiDocumentManager.getInstance(file.project)
        psiDocumentManager.commitDocument(document)

        val offset = caretOffset.get()
        val boundary = blockBoundaryBeforeCaretAt(file, offset, document.trimTrailingHorizontalWhitespace(offset))
        if (boundary == null) {
            return enterAfterForeignBlockOpenAtEndOfFile(file, editor, caretOffset, caretAdvance)
        }
        val baseIndent = document.lineIndentAt(boundary.openStartOffset)
        val bodyIndent = baseIndent + indentUnit(file)
        val leadingLineBreak = document.hasNonWhitespaceBeforeOffsetOnLine(boundary.replaceStartOffset)
        val replacement = buildString {
            if (leadingLineBreak) {
                append('\n')
            }
            append(bodyIndent)
            append('\n')
            append(baseIndent)
        }

        val bodyOffset = boundary.replaceStartOffset +
            (if (leadingLineBreak) 1 else 0) +
            bodyIndent.length
        return insertBodyLine(
            file,
            editor,
            caretOffset,
            caretAdvance,
            BodyLine(boundary.replaceStartOffset, boundary.closeStartOffset, replacement, bodyOffset)
        )
    }

    /** The platform asks the formatter for the indent of a new line only when content follows
     *  the line break, and a line appended after the end of the file gets none. The blocks of Lua
     *  itself are still indented there, through the incomplete statement the parser leaves. A
     *  block xmake opens, one of its scopes, is no block to the parser: the line after
     *  `target("x")` and Enter would start in column one. It is built here, when the caret ends
     *  the last code of the file and the statement before it opens such a block. */
    private fun enterAfterForeignBlockOpenAtEndOfFile(
        file: PsiFile,
        editor: Editor,
        caretOffset: Ref<Int>,
        caretAdvance: Ref<Int>,
    ): EnterHandlerDelegate.Result {
        val document = editor.document
        val offset = caretOffset.get()
        val lineEnd = document.getLineEndOffset(document.getLineNumber(offset))
        val codeEnd = document.trimTrailingHorizontalWhitespace(offset)
        val restOfFile = document.charsSequence.subSequence(codeEnd, document.getTextLength()).toString()
        if (codeEnd == 0 || restOfFile.any { it != '\n' && it != '\r' && it != ' ' && it != '\t' }) {
            return EnterHandlerDelegate.Result.Continue
        }
        val opener = file.findElementAt(codeEnd - 1)
            ?.let { PsiTreeUtil.getParentOfType(it, LuaStatement::class.java, false) }
            ?.takeIf(isForeignBlockOpener)
            ?: return EnterHandlerDelegate.Result.Continue

        val indent = document.lineIndentAt(opener.textRange.startOffset) + indentUnit(file)
        return insertBodyLine(
            file,
            editor,
            caretOffset,
            caretAdvance,
            BodyLine(codeEnd, lineEnd, "\n$indent", codeEnd + 1 + indent.length)
        )
    }

    /** The line of body both branches end with: the whitespace the caret sits in swapped
     *  for [text], the caret moved onto the body, the document recommitted so the platform
     *  sees the new tree. */
    private data class BodyLine(
        val replaceStartOffset: Int,
        val replaceEndOffset: Int,
        val text: String,
        val bodyOffset: Int
    )

    private fun insertBodyLine(
        file: PsiFile,
        editor: Editor,
        caretOffset: Ref<Int>,
        caretAdvance: Ref<Int>,
        line: BodyLine
    ): EnterHandlerDelegate.Result {
        val document = editor.document
        document.replaceString(line.replaceStartOffset, line.replaceEndOffset, line.text)
        PsiDocumentManager.getInstance(file.project).commitDocument(document)

        editor.caretModel.moveToOffset(line.bodyOffset)
        caretOffset.set(line.bodyOffset)
        caretAdvance.set(0)
        return EnterHandlerDelegate.Result.Stop
    }

    private fun blockBoundaryBeforeCaretAt(file: PsiFile, offset: Int, replaceStartOffset: Int): LuaBlockBoundary? {
        val closing = nextNonWhitespaceLeaf(file, offset) ?: return null
        val block = blockBeforeClosingBoundary(closing) ?: return null
        val container = block.parent ?: return null
        val opening = openingBoundaryBefore(block) ?: return null

        if (!isOpeningBoundary(opening, container) || !isClosingBoundary(closing, container, opening)) {
            return null
        }

        return LuaBlockBoundary(
            opening.textRange.startOffset,
            replaceStartOffset,
            closing.textRange.startOffset
        )
    }

    private fun blockBeforeClosingBoundary(closing: PsiElement): LuaBlock? {
        val functionBody = PsiTreeUtil.getParentOfType(closing, LuaFunctionBody::class.java, false)
        if (functionBody != null && closing.node.elementType == tokenType(LuaLexer.END)) {
            return functionBody.children
                .filterIsInstance<LuaBlock>()
                .lastOrNull { it.textRange.endOffset <= closing.textRange.startOffset }
        }

        val statement = PsiTreeUtil.getParentOfType(closing, LuaStatement::class.java, false)
            ?: return null

        return statement.children
            .filterIsInstance<LuaBlock>()
            .lastOrNull { it.textRange.endOffset <= closing.textRange.startOffset }
    }

    private fun openingBoundaryBefore(block: LuaBlock): PsiElement? =
        generateSequence(block.node.treePrev) { it.treePrev }
            .mapNotNull(::lastNonWhitespaceLeaf)
            .firstOrNull()

    private fun isOpeningBoundary(opening: PsiElement, container: PsiElement): Boolean =
        when (container) {
            is LuaFunctionBody -> FUNCTION_BODY_OPENING_TOKENS.contains(opening.node.elementType)
            is LuaStatement -> LUA_BLOCK_OPENING_TOKENS.contains(opening.node.elementType)
            else -> false
        }

    private fun isClosingBoundary(closing: PsiElement, container: PsiElement, opening: PsiElement): Boolean =
        when (container) {
            is LuaFunctionBody -> closing.node.elementType == tokenType(LuaLexer.END)
            is LuaStatement -> when (opening.node.elementType) {
                tokenType(LuaLexer.REPEAT) -> closing.node.elementType == tokenType(LuaLexer.UNTIL)
                tokenType(LuaLexer.THEN) -> LUA_THEN_BLOCK_BOUNDARY_TOKENS.contains(closing.node.elementType)
                tokenType(LuaLexer.ELSE) -> closing.node.elementType == tokenType(LuaLexer.END)
                tokenType(LuaLexer.DO) -> closing.node.elementType == tokenType(LuaLexer.END)
                else -> false
            }

            else -> false
        }

    private fun nextNonWhitespaceLeaf(file: PsiFile, offset: Int): PsiElement? {
        if (offset >= file.textLength) {
            return null
        }

        var leaf = file.findElementAt(offset) ?: return null
        while (leaf is PsiWhiteSpace) {
            leaf = PsiTreeUtil.nextLeaf(leaf) ?: return null
        }
        return leaf
    }

    private fun lastNonWhitespaceLeaf(node: ASTNode): PsiElement? {
        if (node.elementType == TokenType.WHITE_SPACE || node.psi is PsiComment) {
            return null
        }

        var child = node.lastChildNode
        while (child != null) {
            lastNonWhitespaceLeaf(child)?.let { return it }
            child = child.treePrev
        }

        return node.psi.takeUnless { it is PsiWhiteSpace || it is PsiComment }
    }

    private fun Document.lineIndentAt(offset: Int): String {
        val line = getLineNumber(offset)
        val lineStart = getLineStartOffset(line)
        val lineEnd = getLineEndOffset(line)
        val text = charsSequence
        var index = lineStart
        while (index < lineEnd && (text[index] == ' ' || text[index] == '\t')) {
            index++
        }
        return text.subSequence(lineStart, index).toString()
    }

    private fun Document.hasNonWhitespaceBeforeOffsetOnLine(offset: Int): Boolean {
        val lineStart = getLineStartOffset(getLineNumber(offset))
        val text = charsSequence
        var index = lineStart
        while (index < offset) {
            if (text[index] != ' ' && text[index] != '\t') {
                return true
            }
            index++
        }
        return false
    }

    private fun Document.trimTrailingHorizontalWhitespace(offset: Int): Int {
        var index = offset
        val text = charsSequence
        while (index > 0 && (text[index - 1] == ' ' || text[index - 1] == '\t')) {
            index--
        }
        return index
    }

    private fun indentUnit(file: PsiFile): String {
        val indentOptions = CodeStyle.getSettings(file)
            .getCommonSettings(file.language)
            .indentOptions
        return if (indentOptions?.USE_TAB_CHARACTER == true) {
            "\t"
        } else {
            " ".repeat(CodeStyle.getIndentSize(file).coerceAtLeast(1))
        }
    }

    private data class LuaBlockBoundary(
        val openStartOffset: Int,
        val replaceStartOffset: Int,
        val closeStartOffset: Int
    )

    private fun tokenType(token: Int) =
        PSIElementTypeFactory.getTokenIElementTypes(language)[token]

    private val FUNCTION_BODY_OPENING_TOKENS = luaTokenSet(language, LuaLexer.CP)
    private val LUA_BLOCK_OPENING_TOKENS = luaTokenSet(
        language,
        LuaLexer.DO,
        LuaLexer.THEN,
        LuaLexer.ELSE,
        LuaLexer.REPEAT
    )
    private val LUA_THEN_BLOCK_BOUNDARY_TOKENS = luaTokenSet(
        language,
        LuaLexer.ELSEIF,
        LuaLexer.ELSE,
        LuaLexer.END
    )
}
