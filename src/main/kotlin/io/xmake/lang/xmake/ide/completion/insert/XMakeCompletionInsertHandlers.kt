package io.xmake.lang.xmake.ide.completion.insert

import com.intellij.application.options.CodeStyle
import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.completion.InsertHandler
import com.intellij.codeInsight.completion.InsertionContext
import com.intellij.codeInsight.completion.util.ParenthesesInsertHandler
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.openapi.editor.Document
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.editor.formatting.LuaIndentWidth
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.analysis.context.DomainState
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.analysis.context.namespaceDepth
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionEndKeywordOrNull
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import io.xmake.lang.xmake.language.XMakeLanguage
import kotlin.math.max

object XMakeCompletionInsertHandlers {

    private data class InsertPlan(
        val text: String,
        val caretOffsetInText: Int
    )

    /** A call taken from the lookup gets its parentheses and, as when the user
     *  types `(`, the hint about its parameters. A `(` that takes the call is
     *  its opening parenthesis: the platform would otherwise type it, and its
     *  pair, on top of the pair the generic handler adds. */
    private val callInsertHandler = InsertHandler<LookupElement> { context, item ->
        if (context.completionChar == '(') {
            context.commitDocument()
            val document = context.document
            val argumentsStart = context.tailOffset
            val opensArguments = argumentsStart < document.textLength && document.charsSequence[argumentsStart] == '('
            if (!opensArguments) {
                document.insertString(argumentsStart, "()")
            }
            context.setAddCompletionChar(false)
            context.setTailOffset(argumentsStart + 1)
            context.editor.caretModel.moveToOffset(argumentsStart + 1)
        } else {
            ParenthesesInsertHandler.getInstance(true).handleInsert(context, item)
        }
        AutoPopupController.getInstance(context.project).autoPopupParameterInfo(context.editor, null)
    }

    fun handlerFor(insertKind: ApiCompletionInsertKind, name: String): InsertHandler<LookupElement> =
        when (insertKind) {
            ApiCompletionInsertKind.STRUCTURAL_ENTRY -> StructuralEntryInsertHandler(name)
            ApiCompletionInsertKind.STRUCTURAL_END -> StructuralEndInsertHandler(name)
            ApiCompletionInsertKind.CALL_WITH_PARENTHESES -> callInsertHandler
            ApiCompletionInsertKind.CALLBACK_BLOCK -> CallbackBlockInsertHandler(name)
        }

    /** A candidate that is the whole value of a string argument: it replaces the
     *  string's content, including whatever was left of the old text after the caret. */
    fun replacesStringContent(value: String): InsertHandler<LookupElement> =
        StringContentInsertHandler(value)

    /** A value chosen where the argument was a bare name or still empty: the
     *  platform has put the value's name where the typed text was; this makes
     *  it the Lua string the argument needs. */
    fun replacesArgumentWithLuaString(value: String): InsertHandler<LookupElement> =
        LuaStringArgumentInsertHandler(value)

    /** [text] as a short Lua string literal. */
    fun luaStringLiteral(text: String): String = "\"${text.replace("\\", "\\\\").replace("\"", "\\\"")}\""

    /** A key chosen in a scope table gets ` = ` for its value, unless the value slot is typed already. */
    val tableKeyFollowedByValue: InsertHandler<LookupElement> = InsertHandler { context, _ ->
        val document = context.document
        var next = context.tailOffset
        while (next < document.textLength && document.charsSequence[next].isWhitespace()) {
            next++
        }
        if (document.charsSequence.getOrNull(next) != '=') {
            val valueOffset = context.tailOffset + " = ".length
            document.insertString(context.tailOffset, " = ")
            context.setTailOffset(valueOffset)
        }
        context.editor.caretModel.moveToOffset(context.tailOffset)
    }

    private class StructuralEntryInsertHandler(
        private val keyword: String
    ) : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            val document = context.document
            val lineStartOffset = lineStartOffset(document, context.startOffset)
            val linePrefixBlank = isLinePrefixBlank(document, context.startOffset)
            val replaceStart = if (linePrefixBlank) lineStartOffset else context.startOffset
            val state = domainState(context.file, replaceStart)
            val insertPlan = if (linePrefixBlank) {
                entryBlockInsertPlan(keyword, context.file, state)
            } else {
                entryInsertPlan(keyword)
            }

            document.replaceString(replaceStart, context.tailOffset, insertPlan.text)
            context.editor.caretModel.moveToOffset(replaceStart + insertPlan.caretOffsetInText)
            context.commitDocument()
        }
    }

    private class StructuralEndInsertHandler(
        private val keyword: String
    ) : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            val document = context.document
            val linePrefixBlank = isLinePrefixBlank(document, context.startOffset)
            val replaceStart = if (linePrefixBlank) lineStartOffset(document, context.startOffset) else context.startOffset
            val state = domainState(context.file, replaceStart)
            val indentDepth = structuralEndIndentDepth(keyword, state)
            val text = buildString {
                if (linePrefixBlank) {
                    append(indentString(context.file, indentDepth))
                }
                append(keyword)
                append("()")
            }

            document.replaceString(replaceStart, context.tailOffset, text)
            context.editor.caretModel.moveToOffset(replaceStart + text.length)
            context.commitDocument()
        }
    }

    private class StringContentInsertHandler(
        private val value: String
    ) : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            context.commitDocument()
            val string = PsiTreeUtil.getParentOfType(
                context.file.findElementAt(context.startOffset),
                LuaString::class.java,
                false,
            )
            val contentEnd = string
                ?.let(LuaStaticStringLiterals::contentRange)
                ?.endOffset
                ?: context.tailOffset
            context.document.replaceString(context.startOffset, contentEnd, value)
            context.setTailOffset(context.startOffset + value.length)
            context.editor.caretModel.moveToOffset(context.tailOffset)
        }
    }

    private class LuaStringArgumentInsertHandler(
        private val value: String
    ) : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            context.commitDocument()
            val text = luaStringLiteral(value)
            context.document.replaceString(context.startOffset, context.tailOffset, text)
            context.setTailOffset(context.startOffset + text.length)
            context.editor.caretModel.moveToOffset(context.tailOffset)
        }
    }

    private class CallbackBlockInsertHandler(
        private val keyword: String
    ) : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            if (context.completionChar == '(') {
                context.setAddCompletionChar(false)
            }
            val document = context.document
            val lineStartOffset = lineStartOffset(document, context.startOffset)
            val linePrefixBlank = isLinePrefixBlank(document, context.startOffset)
            val replaceStart = context.startOffset
            val scope = domainState(context.file, lineStartOffset).configurationType
            val receiver = receiverParameters(scope)

            val (inserted, caretOffsetInText) = if (linePrefixBlank) {
                val indent = document.charsSequence
                    .subSequence(lineStartOffset, context.startOffset)
                    .toString()
                // Empty body line without trailing whitespace: the editor's
                // auto-indent owns the body indentation while typing.
                val header = "$keyword(function ($receiver)\n"
                val text = header + "\n" + indent + "end)"
                val caret = header.length
                text to caret
            } else {
                val text = "$keyword(function ($receiver) end)"
                val caret = keyword.length + "function ($receiver)".length + 1
                text to caret
            }

            document.replaceString(replaceStart, context.tailOffset, inserted)
            context.editor.caretModel.moveToOffset(replaceStart + caretOffsetInText)
            context.commitDocument()
        }

        /**
         * The callback's parameters in [scope]. The snapshot keys a scope-specific
         * signature by scope (`toolchain.on_load`, `target.on_test`, `task.on_run`);
         * a scope-less entry is the target signature, which rule scripts share.
         * Without any entry, the instance-bearing scopes name their instance.
         */
        private fun receiverParameters(scope: ConfigurationDomainType?): String {
            val signatures = buildList {
                scope?.toDescriptionKeywordOrNull()?.let { add("$it.$keyword") }
                if (scope == ConfigurationDomainType.RULE) add("target.$keyword")
                add(keyword)
            }
            XMakeApiSignatures.callbackReceivers(signatures)?.let { return it }
            return when (scope) {
                ConfigurationDomainType.TARGET, ConfigurationDomainType.RULE -> "target"
                ConfigurationDomainType.OPTION -> "option"
                ConfigurationDomainType.PACKAGE -> "package"
                else -> ""
            }
        }
    }

    /** The entry inserted where an argument is expected, `target("")`, the caret
     *  between the parentheses. */
    private fun entryInsertPlan(keyword: String): InsertPlan =
        InsertPlan(
            text = "$keyword(\"\")",
            caretOffsetInText = keyword.length + 2
        )

    /** The entry inserted on an empty line of the description: it opens its scope as a
     *  block, closing the scope the line sits in first. */
    private fun entryBlockInsertPlan(keyword: String, file: PsiFile, state: DomainState): InsertPlan {
        val baseIndentDepth = namespaceDepth(state.root)
        val baseIndent = indentString(file, baseIndentDepth)
        val bodyIndent = indentString(file, baseIndentDepth + 1)
        val currentScopeEnd = state.configurationType?.toDescriptionEndKeywordOrNull()
        val entryText = "$keyword(\"\")"
        val endKeyword = closingKeywordForEntry(keyword)

        val prefix = buildString {
            if (state.domain == DomainKind.CONFIGURATION && currentScopeEnd != null) {
                append(baseIndent)
                append(currentScopeEnd)
                append("()")
                append("\n\n")
            }
        }

        val text = buildString {
            append(prefix)
            append(baseIndent)
            append(entryText)
            append('\n')
            append(bodyIndent)
            append('\n')
            append(baseIndent)
            append(endKeyword)
            append("()")
        }

        return InsertPlan(
            text = text,
            caretOffsetInText = prefix.length + baseIndent.length + keyword.length + 2
        )
    }

    private fun closingKeywordForEntry(keyword: String): String =
        when {
            DescriptionScopeCallClassifier.classify(keyword) is DescriptionScopeCall.NamespaceEntry ->
                DescriptionScopeCallClassifier.NAMESPACE_END_NAME
            else -> "${keyword}_end"
        }

    private fun structuralEndIndentDepth(keyword: String, state: DomainState): Int =
        when {
            DescriptionScopeCallClassifier.classify(keyword) is DescriptionScopeCall.NamespaceEnd ->
                max(namespaceDepth(state.root) - 1, 0)

            else -> namespaceDepth(state.root)
        }

    private fun indentString(file: PsiFile, depth: Int): String {
        val settings = CodeStyle.getSettings(file)
        val indentOptions = settings
            .getCommonSettings(XMakeLanguage.INSTANCE)
            .indentOptions
            ?: settings.getIndentOptions(file.fileType)

        return LuaIndentWidth.indentString(indentOptions, depth)
    }

    private fun domainState(file: PsiFile, offset: Int): DomainState =
        PsiDomainContextQuery.stateAt(file, offset.coerceIn(0, file.textLength))

    private fun lineStartOffset(document: Document, offset: Int): Int =
        document.getLineStartOffset(document.getLineNumber(offset.coerceIn(0, document.textLength)))

    private fun isLinePrefixBlank(document: Document, offset: Int): Boolean {
        val safeOffset = offset.coerceIn(0, document.textLength)
        val lineStart = lineStartOffset(document, safeOffset)
        return document.charsSequence
            .subSequence(lineStart, safeOffset)
            .all { it == ' ' || it == '\t' }
    }

}
