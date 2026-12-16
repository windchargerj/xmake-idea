package io.xmake.lang.xmake.ide.completion.site

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.text.LuaLexicalPrimitives
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.language.XMakeFile

/** The original PSI, completion copy and live text for one synchronous request. */
internal class CompletionSite private constructor(parameters: CompletionParameters, val project: Project) {
    val editor = parameters.editor
    val offset = parameters.offset
    val originalFile = parameters.originalFile

    // The completion copy includes the placeholder, even when the original PSI is incomplete.
    val completionPosition = parameters.position

    // At EOF the only leaf at the caret may be the dummy identifier in the copy.
    val position = parameters.originalPosition ?: parameters.position
    val identifier by lazy(LazyThreadSafetyMode.NONE) {
        PsiTreeUtil.getParentOfType(position, LuaIdentifier::class.java) ?: position
    }

    val originalXMakeFile by lazy(LazyThreadSafetyMode.NONE) { originalFile.asXMakeFile() }

    private fun PsiFile.asXMakeFile(): XMakeFile? =
        this as? XMakeFile ?: virtualFile?.let { PsiManager.getInstance(project).findFile(it) as? XMakeFile }

    // Only the live receiver range is valid for replacement and lookup in the original file.
    private val typedMemberAccess by lazy(LazyThreadSafetyMode.NONE) {
        MemberAccessSyntaxDetector.fromDocument(editor)
    }
    val memberAccess by lazy(LazyThreadSafetyMode.NONE) {
        typedMemberAccess ?: MemberAccessSyntaxDetector.fromPsi(position)
    }

    // A trailing dot can leave the suffix of saved.base.json. outside the recovered hook.
    // Resolve the binding and list its members in the scope of the same root identifier.
    val receiverPosition by lazy(LazyThreadSafetyMode.NONE) {
        val syntax = memberAccess ?: return@lazy position
        val start = syntax.receiverRange?.startOffset ?: return@lazy position
        val original = originalXMakeFile?.findElementAt(start)
        if (original is LuaIdentifier && original.text == syntax.bindingName) return@lazy original
        val copy = completionPosition.containingFile?.findElementAt(start)
        copy?.takeIf { it is LuaIdentifier && it.text == syntax.bindingName } ?: original ?: position
    }

    val memberView by lazy(LazyThreadSafetyMode.NONE) { LookupContext.at(receiverPosition).forCompletion() }

    /** Match only the text after the separator, excluding the completion placeholder. */
    val memberPrefix: String
        get() {
            val range = typedMemberAccess?.receiverRange ?: return ""
            val document = editor.document
            val start = (range.endOffset + 1).coerceAtMost(document.textLength)
            val end = editor.caretModel.offset.coerceAtLeast(start)
            return document.charsSequence.subSequence(start, end).toString().substringBefore("IntellijIdeaRulezzz")
        }

    // A separator can follow an expression that we cannot recover as a named receiver.
    val hasMemberSeparator: Boolean
        get() = LuaMemberAccessTextRecovery.detectMemberAccessSyntax(editor.document.text, editor.caretModel.offset) != null

    val identifierPrefix: String
        get() {
            val text = editor.document.charsSequence
            val end = offset.coerceIn(0, text.length)
            var start = end
            while (start > 0 && LuaLexicalPrimitives.isIdentifierPart(text[start - 1])) start--
            return text.subSequence(start, end).toString().substringBefore("IntellijIdeaRulezzz")
        }

    val semanticView: ApiLookupView by lazy(LazyThreadSafetyMode.NONE) {
        originalXMakeFile?.let { LookupContext.at(it, offset) } ?: LookupContext.at(position)
    }

    // Only suggestions may use the definition scope when callers are unknown.
    val completionView: ApiLookupView by lazy(LazyThreadSafetyMode.NONE) { semanticView.forCompletion() }

    companion object {
        fun from(parameters: CompletionParameters): CompletionSite? =
            parameters.editor.project?.let { CompletionSite(parameters, it) }
    }
}
