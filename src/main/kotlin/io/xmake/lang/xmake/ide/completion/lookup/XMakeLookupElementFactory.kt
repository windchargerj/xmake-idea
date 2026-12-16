package io.xmake.lang.xmake.ide.completion.lookup

import com.intellij.codeInsight.completion.util.ParenthesesInsertHandler
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.icons.AllIcons
import io.xmake.lang.lua.editor.completion.LuaNameCompletion
import io.xmake.lang.lua.editor.completion.LuaNameKind
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntry
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntryKind
import io.xmake.lang.xmake.ide.completion.candidates.XMakeCompletionCandidate
import io.xmake.lang.xmake.ide.completion.insert.XMakeCompletionInsertHandlers

internal object XMakeLookupElementFactory {

    fun completion(candidate: XMakeCompletionCandidate): LookupElementBuilder =
        when (candidate) {
            is XMakeCompletionCandidate.Api -> apiCompletion(candidate.entry)
            is XMakeCompletionCandidate.Module -> moduleCompletion(candidate.name, candidate.typeText)
            is XMakeCompletionCandidate.ModulePath -> modulePathCompletion(candidate.name)
            is XMakeCompletionCandidate.PolicyName -> policyNameCompletion(candidate.name)
            is XMakeCompletionCandidate.Label -> labelCompletion(candidate.name)
            is XMakeCompletionCandidate.FilePath -> pathCompletion(candidate.name)
            is XMakeCompletionCandidate.EnumValue -> enumValueCompletion(candidate.name, candidate.paramName)
            is XMakeCompletionCandidate.Name -> nameCompletion(candidate.name, candidate.typeText)
            is XMakeCompletionCandidate.VisibleDeclaration -> declarationCompletion(candidate.declaration)
            is XMakeCompletionCandidate.Keyword -> keywordCompletion(candidate.keyword)
            is XMakeCompletionCandidate.TableKey -> tableKeyCompletion(candidate.key, candidate.signature, candidate.scope)
        }

    private fun tableKeyCompletion(key: String, signature: String?, scope: String): LookupElementBuilder =
        LookupElementBuilder.create(key)
            .withIcon(AllIcons.Nodes.Parameter)
            .withTailText(signature)
            .withTypeText(scope)
            .withInsertHandler(XMakeCompletionInsertHandlers.tableKeyFollowedByValue)

    /** An API offered by name, its parameter list behind it as in Kotlin and Java.
     *  The entry is the lookup object, so the char filter and the documentation
     *  can tell what is on offer. */
    private fun apiCompletion(entry: ApiCompletionEntry): LookupElementBuilder {
        val builder = LookupElementBuilder.create(entry, entry.name)
            .withIcon(iconFor(entry.kind))
            .withTypeText(entry.typeText)
            .let { element -> entry.signature?.let { element.withTailText(it) } ?: element }

        return builder.withInsertHandler(
            XMakeCompletionInsertHandlers.handlerFor(entry.insertKind, entry.name)
        )
    }

    private fun moduleCompletion(moduleName: String, typeText: String): LookupElementBuilder =
        LookupElementBuilder.create(moduleName)
            .withIcon(AllIcons.Nodes.Package)
            .withTypeText(typeText)

    private fun modulePathCompletion(moduleName: String): LookupElementBuilder =
        LookupElementBuilder.create(moduleName)
            .withIcon(AllIcons.Nodes.Package)
            .withTypeText("module")
            .withInsertHandler(XMakeCompletionInsertHandlers.replacesStringContent(moduleName))

    private fun enumValueCompletion(name: String, paramName: String): LookupElementBuilder =
        LookupElementBuilder.create(name)
            .withIcon(AllIcons.Nodes.Property)
            .withTypeText(paramName)
            .withInsertHandler(XMakeCompletionInsertHandlers.replacesStringContent(name))

    private fun nameCompletion(name: String, typeText: String): LookupElementBuilder =
        LookupElementBuilder.create(name)
            .withIcon(AllIcons.Nodes.Property)
            .withTypeText(typeText)
            .withInsertHandler(XMakeCompletionInsertHandlers.replacesStringContent(name))

    private fun pathCompletion(name: String): LookupElementBuilder =
        LookupElementBuilder.create(name)
            .withIcon(AllIcons.Nodes.Folder)
            .withTypeText("path")
            .withInsertHandler(XMakeCompletionInsertHandlers.replacesStringContent(name))

    private fun labelCompletion(name: String): LookupElementBuilder =
        LookupElementBuilder.create(name)
            .withIcon(AllIcons.Nodes.Tag)
            .withTypeText("label")

    private fun policyNameCompletion(policyName: String): LookupElementBuilder =
        LookupElementBuilder.create(policyName)
            .withIcon(AllIcons.Nodes.Property)
            .withTypeText("policy")
            .withInsertHandler(XMakeCompletionInsertHandlers.replacesStringContent(policyName))

    private fun declarationCompletion(declaration: LuaNameCompletion): LookupElementBuilder =
        when (declaration.kind) {
            LuaNameKind.LOCAL_FUNCTION, LuaNameKind.GLOBAL_FUNCTION ->
                LookupElementBuilder.create(declaration.name)
                    .withIcon(AllIcons.Nodes.Function)
                    .withTypeText(if (declaration.kind == LuaNameKind.GLOBAL_FUNCTION) "global function" else "local function")
                    .withInsertHandler(ParenthesesInsertHandler.getInstance(true))

            LuaNameKind.PARAMETER ->
                LookupElementBuilder.create(declaration.name)
                    .withIcon(AllIcons.Nodes.Parameter)
                    .withTypeText("parameter")

            LuaNameKind.LOCAL_VARIABLE, LuaNameKind.GLOBAL_VARIABLE ->
                LookupElementBuilder.create(declaration.name)
                    .withIcon(AllIcons.Nodes.Variable)
                    .withTypeText(if (declaration.kind == LuaNameKind.GLOBAL_VARIABLE) "global" else "local")
        }

    private fun keywordCompletion(keyword: String): LookupElementBuilder =
        LookupElementBuilder.create(keyword)
            .withBoldness(true)
            .withTypeText("keyword")

    /** A value offered where the argument is a bare name or still empty: it is
     *  shown, and put in the document, as the Lua string the argument needs. */
    fun asLuaString(element: LookupElementBuilder): LookupElementBuilder =
        element
            .withPresentableText(XMakeCompletionInsertHandlers.luaStringLiteral(element.lookupString))
            .withInsertHandler(XMakeCompletionInsertHandlers.replacesArgumentWithLuaString(element.lookupString))

    private fun iconFor(kind: ApiCompletionEntryKind?) =
        when (kind) {
            ApiCompletionEntryKind.METHOD -> AllIcons.Nodes.Method
            ApiCompletionEntryKind.FUNCTION, null -> AllIcons.Nodes.Function
        }
}
