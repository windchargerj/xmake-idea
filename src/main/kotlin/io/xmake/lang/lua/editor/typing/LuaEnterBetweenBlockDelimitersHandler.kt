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
        val manager = PsiDocumentManager.getInstance(file.project)
        manager.commitDocument(document)

        val offset = caretOffset.get()
        val line = bodyBetweenDelimiters(file, document, offset)
            ?: bodyAfterForeignOpenerAtEof(file, document, offset)
            ?: return EnterHandlerDelegate.Result.Continue

        document.replaceString(line.replaceStartOffset, line.replaceEndOffset, line.text)
        manager.commitDocument(document)
        editor.caretModel.moveToOffset(line.bodyOffset)
        caretOffset.set(line.bodyOffset)
        caretAdvance.set(0)
        return EnterHandlerDelegate.Result.Stop
    }

    private data class BodyLine(
        val replaceStartOffset: Int,
        val replaceEndOffset: Int,
        val text: String,
        val bodyOffset: Int
    )

    private fun bodyBetweenDelimiters(file: PsiFile, document: Document, offset: Int): BodyLine? {
        val boundary = blockBoundaryBeforeCaretAt(file, document, offset) ?: return null
        val baseIndent = document.lineIndentAt(boundary.openStartOffset)
        val start = boundary.replaceStartOffset
        val lineBreak = if (document.hasNonWhitespaceBeforeOffsetOnLine(start)) "\n" else ""
        val beforeCaret = lineBreak + baseIndent + indentUnit(file)
        return BodyLine(start, boundary.closeStartOffset, "$beforeCaret\n$baseIndent", start + beforeCaret.length)
    }

    // At EOF the formatter has no following token to indent, and Lua sees no open block
    // after a scope-opening call such as target("x").
    private fun bodyAfterForeignOpenerAtEof(file: PsiFile, document: Document, offset: Int): BodyLine? {
        val codeEnd = document.trimTrailingHorizontalWhitespace(offset)
        if (codeEnd == 0) return null
        val rest = document.charsSequence.subSequence(codeEnd, document.textLength)
        if (rest.any { it != '\n' && it != '\r' && it != ' ' && it != '\t' }) return null

        val lastLeaf = file.findElementAt(codeEnd - 1) ?: return null
        val opener = PsiTreeUtil.getParentOfType(lastLeaf, LuaStatement::class.java, false) ?: return null
        if (!isForeignBlockOpener(opener)) return null

        val lineEnd = document.getLineEndOffset(document.getLineNumber(offset))
        val indent = document.lineIndentAt(opener.textRange.startOffset) + indentUnit(file)
        return BodyLine(codeEnd, lineEnd, "\n$indent", codeEnd + 1 + indent.length)
    }

    private fun blockBoundaryBeforeCaretAt(file: PsiFile, document: Document, offset: Int): LuaBlockBoundary? {
        val closing = nextNonWhitespaceLeaf(file, offset) ?: return null
        val closeStart = closing.textRange.startOffset
        if (offset > closeStart) return null
        val block = blockBeforeClosingBoundary(closing) ?: return null
        val container = block.parent ?: return null
        val opening = openingBoundaryBefore(block) ?: return null

        if (!isOpeningBoundary(opening, container) || !isClosingBoundary(closing, container, opening)) {
            return null
        }

        // Earlier comments and statements stay in place. Left of the caret we only trim
        // horizontal whitespace on this line; to the right the whole gap must be whitespace.
        if (offset < opening.textRange.endOffset) return null
        val text = document.charsSequence
        for (index in offset until closeStart) {
            if (!text[index].isWhitespace()) return null
        }

        return LuaBlockBoundary(
            opening.textRange.startOffset,
            document.trimTrailingHorizontalWhitespace(offset),
            closeStart
        )
    }

    private fun blockBeforeClosingBoundary(closing: PsiElement): LuaBlock? {
        val functionBody = PsiTreeUtil.getParentOfType(closing, LuaFunctionBody::class.java, false)
        val container = if (functionBody != null && closing.node.elementType == tokenType(LuaLexer.END)) {
            functionBody
        } else {
            PsiTreeUtil.getParentOfType(closing, LuaStatement::class.java, false) ?: return null
        }
        return container.children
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
                tokenType(LuaLexer.ELSE), tokenType(LuaLexer.DO) -> closing.node.elementType == tokenType(LuaLexer.END)
                else -> false
            }

            else -> false
        }

    private fun nextNonWhitespaceLeaf(file: PsiFile, offset: Int): PsiElement? {
        if (offset >= file.textLength) {
            return null
        }

        var leaf = file.findElementAt(offset) ?: return null
        // From inside whitespace, nextLeaf visits the empty block before its closing keyword.
        while (leaf is PsiWhiteSpace || (leaf is LuaBlock && leaf.textLength == 0)) {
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
