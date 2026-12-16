package io.xmake.lang.xmake.ide.completion.insert

import com.intellij.application.options.CodeStyle
import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.completion.InsertHandler
import com.intellij.codeInsight.completion.InsertionContext
import com.intellij.codeInsight.completion.util.ParenthesesInsertHandler
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.editor.formatting.LuaIndentWidth
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.arguments.ApiSignatures
import io.xmake.lang.xmake.analysis.scopes.domainStateAt
import io.xmake.lang.xmake.analysis.scopes.model.namespaceDepth
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionEndKeywordOrNull
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import io.xmake.lang.xmake.language.XMakeLanguage

object XMakeCompletionInsertHandlers {

    fun handlerFor(insertKind: ApiCompletionInsertKind, name: String): InsertHandler<LookupElement> =
        when (insertKind) {
            ApiCompletionInsertKind.STRUCTURAL_ENTRY -> InsertHandler { context, _ -> context.insertEntry(name) }
            ApiCompletionInsertKind.STRUCTURAL_END -> InsertHandler { context, _ -> context.insertEnd(name) }
            ApiCompletionInsertKind.CALL_WITH_PARENTHESES -> callInsertHandler
            ApiCompletionInsertKind.CALLBACK_BLOCK -> InsertHandler { context, _ -> context.insertCallback(name) }
        }

    // A typed '(' accepts the item. Letting the platform type it again would duplicate the pair.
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

    // Replace the suffix after the caret too, preserving the surrounding quotes.
    fun replacesStringContent(value: String): InsertHandler<LookupElement> = InsertHandler { context, _ ->
        context.commitDocument()
        val leaf = context.file.findElementAt(context.startOffset)
        val string = PsiTreeUtil.getParentOfType(leaf, LuaString::class.java, false)
        val end = string?.let(LuaStaticStringLiterals::contentRange)?.endOffset ?: context.tailOffset
        context.replaceArgument(value, end)
    }

    fun replacesArgumentWithLuaString(value: String): InsertHandler<LookupElement> = InsertHandler { context, _ ->
        context.commitDocument()
        context.replaceArgument(luaStringLiteral(value), context.tailOffset)
    }

    private fun InsertionContext.replaceArgument(text: String, end: Int) {
        document.replaceString(startOffset, end, text)
        setTailOffset(startOffset + text.length)
        editor.caretModel.moveToOffset(tailOffset)
    }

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

    private fun InsertionContext.insertEntry(keyword: String) {
        val lineStart = lineStart()
        val entry = "$keyword(\"\")"
        val nameOffset = keyword.length + 2
        if (!hasOnlyIndentBefore(lineStart)) {
            replaceCall(startOffset, entry, nameOffset)
            return
        }

        val state = file.domainStateAt(lineStart)
        val depth = namespaceDepth(state.primaryScope.root)
        val indent = indentString(file, depth)
        val bodyIndent = indentString(file, depth + 1)
        val currentEnd = state.primaryScope.configurationScopeKind?.toDescriptionEndKeywordOrNull()
        val closing = if (DescriptionScopeCallClassifier.classify(keyword) is DescriptionScopeCall.NamespaceEntry) {
            DescriptionScopeCallClassifier.NAMESPACE_END_NAME
        } else {
            "${keyword}_end"
        }

        // A sibling block closes the current configuration but stays in the same namespace.
        val prefix = if (state.primaryScope.domain == DomainKind.CONFIGURATION && currentEnd != null) {
            "$indent$currentEnd()\n\n"
        } else ""
        val block = "$prefix$indent$entry\n$bodyIndent\n$indent$closing()"
        replaceCall(lineStart, block, prefix.length + indent.length + nameOffset)
    }

    private fun InsertionContext.insertEnd(keyword: String) {
        val lineStart = lineStart()
        if (!hasOnlyIndentBefore(lineStart)) {
            replaceCall(startOffset, "$keyword()")
            return
        }

        val state = file.domainStateAt(lineStart)
        val depth = namespaceDepth(state.primaryScope.root)
        val closesNamespace = DescriptionScopeCallClassifier.classify(keyword) is DescriptionScopeCall.NamespaceEnd
        val indent = indentString(file, if (closesNamespace) (depth - 1).coerceAtLeast(0) else depth)
        replaceCall(lineStart, "$indent$keyword()")
    }

    private fun InsertionContext.insertCallback(keyword: String) {
        if (completionChar == '(') setAddCompletionChar(false)
        val lineStart = lineStart()
        val scopeKind = file.domainStateAt(lineStart).primaryScope.configurationScopeKind
        val receiver = receiverParameters(keyword, scopeKind)
        val header = "$keyword(function ($receiver)"
        if (hasOnlyIndentBefore(lineStart)) {
            val indent = document.charsSequence.subSequence(lineStart, startOffset).toString()
            // Leave the body line empty so the editor can auto-indent as the user types.
            replaceCall(startOffset, "$header\n\n${indent}end)", header.length + 1)
        } else {
            replaceCall(startOffset, "$header end)", header.length)
        }
    }

    private fun receiverParameters(keyword: String, scopeKind: ConfigurationScopeKind?): String {
        val signatures = buildList {
            scopeKind?.toDescriptionKeywordOrNull()?.let { add("$it.$keyword") }
            // Rule hooks share target signatures unless they provide their own.
            if (scopeKind == ConfigurationScopeKind.RULE) add("target.$keyword")
            add(keyword)
        }
        ApiSignatures.callbackReceivers(signatures)?.let { return it }
        return when (scopeKind) {
            ConfigurationScopeKind.TARGET, ConfigurationScopeKind.RULE -> "target"
            ConfigurationScopeKind.OPTION -> "option"
            ConfigurationScopeKind.PACKAGE -> "package"
            else -> ""
        }
    }

    private fun InsertionContext.replaceCall(start: Int, text: String, caret: Int = text.length) {
        document.replaceString(start, tailOffset, text)
        editor.caretModel.moveToOffset(start + caret)
        commitDocument()
    }

    private fun InsertionContext.lineStart(): Int {
        val offset = startOffset.coerceIn(0, document.textLength)
        return document.getLineStartOffset(document.getLineNumber(offset))
    }

    private fun InsertionContext.hasOnlyIndentBefore(lineStart: Int): Boolean {
        val offset = startOffset.coerceIn(0, document.textLength)
        return document.charsSequence.subSequence(lineStart, offset).all { it == ' ' || it == '\t' }
    }

    private fun indentString(file: PsiFile, depth: Int): String {
        val settings = CodeStyle.getSettings(file)
        val indentOptions = settings
            .getCommonSettings(XMakeLanguage.INSTANCE)
            .indentOptions
            ?: settings.getIndentOptions(file.fileType)

        return LuaIndentWidth.indentString(indentOptions, depth)
    }
}
