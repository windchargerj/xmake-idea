package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionProvider
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.PlainPrefixMatcher
import com.intellij.codeInsight.completion.PrioritizedLookupElement
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.editor.completion.LuaCompletionCandidateSource
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery
import io.xmake.lang.lua.text.LuaStringTextScanner
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemantic
import io.xmake.lang.xmake.analysis.arguments.XMakeArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.XMakeUsedArgumentValues
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.ide.completion.candidates.XMakeApiCompletionSource
import io.xmake.lang.xmake.ide.completion.candidates.XMakeCompletionCandidate
import io.xmake.lang.xmake.ide.completion.candidates.XMakeCompletionCandidateCollector
import io.xmake.lang.xmake.ide.completion.candidates.XMakeModuleCompletionSource
import io.xmake.lang.xmake.ide.completion.candidates.XMakePathCompletionSource
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.context.CompletionSyntaxContext
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.ide.completion.lookup.XMakeLookupElementFactory
import io.xmake.lang.xmake.ide.completion.member.CompletionMemberAccessUnderCaret

class XMakeCompletionProvider : CompletionProvider<CompletionParameters>() {

    override fun addCompletions(
        parameters: CompletionParameters,
        context: com.intellij.util.ProcessingContext,
        result: CompletionResultSet
    ) {
        ProgressManager.checkCanceled()

        val project = parameters.editor.project ?: return
        if (DumbService.getInstance(project).isDumb) {
            addDumbModeCompletions(parameters, result)
            return
        }

        val place = parameters.originalPosition ?: parameters.position

        if (CompletionSyntaxContext.isInsideComment(parameters)) {
            return
        }

        val gotoLabels = LuaCompletionCandidateSource.labelsAfterGoto(place)
        if (gotoLabels != null) {
            addCandidates(gotoLabels.map(XMakeCompletionCandidate::Label), result)
            result.stopHere()
            return
        }

        val completionContext = CompletionContextDetector.detect(parameters)
        if (CompletionSyntaxContext.isInsideStringLiteral(place) &&
            completionContext !is CompletionContext.ArgumentValue
        ) {
            return
        }

        if (!addsContextCompletions(project, parameters, place, completionContext, result)) {
            addIdentifierCompletions(project, parameters, place, result)
        }
    }

    /** The completions of every context but a bare identifier, which goes on to the names in
     *  scope. Whether the context had its own completions. */
    private fun addsContextCompletions(
        project: Project,
        parameters: CompletionParameters,
        place: PsiElement,
        completionContext: CompletionContext,
        result: CompletionResultSet,
    ): Boolean {
        when (completionContext) {
            is CompletionContext.MemberAccess ->
                addMemberCompletions(project, parameters, completionContext, result)

            is CompletionContext.ArgumentValue ->
                addArgumentValueCompletions(project, completionContext, parameters, place, result)

            is CompletionContext.ScopeTableKey ->
                addScopeTableKeyCompletions(completionContext, result)

            is CompletionContext.OptionTableKey ->
                addOptionTableKeyCompletions(project, completionContext, parameters, place, result)

            CompletionContext.Unknown -> Unit
            CompletionContext.Identifier -> return false
        }
        return true
    }

    private fun addIdentifierCompletions(
        project: Project,
        parameters: CompletionParameters,
        place: PsiElement,
        result: CompletionResultSet,
    ) {
        if (CompletionSyntaxContext.isInsideTableConstructor(place) &&
            !CompletionSyntaxContext.shouldAllowIdentifierCompletionInTable(place)
        ) {
            return
        }
        tryIdentifierCompletion(project, parameters, result)
    }

    private fun addDumbModeCompletions(
        parameters: CompletionParameters,
        result: CompletionResultSet
    ) {
        val caretOffset = parameters.editor.caretModel.offset
        val analysisPosition = parameters.originalPosition ?: parameters.position
        val documentText = parameters.editor.document.text
        if (CompletionSyntaxContext.isInsideComment(parameters) ||
            CompletionSyntaxContext.isInsideStringLiteral(analysisPosition) ||
            LuaStringTextScanner.isInsideLongBracketString(documentText, caretOffset, ProgressManager::checkCanceled) ||
            isInsideUnclosedShortStringOnCurrentLine(parameters, caretOffset)
        ) {
            return
        }
        if (LuaMemberAccessTextRecovery.detectMemberAccessSyntax(documentText, caretOffset) != null) {
            return
        }
        addCandidates(XMakeCompletionCandidateCollector.luaKeywordCompletions(), result)
        result.stopHere()
    }

    private fun isInsideUnclosedShortStringOnCurrentLine(
        parameters: CompletionParameters,
        caretOffset: Int
    ): Boolean {
        val document = parameters.editor.document
        val normalizedCaretOffset = caretOffset.coerceIn(0, document.textLength)
        val lineStartOffset = document.getLineStartOffset(document.getLineNumber(normalizedCaretOffset))
        return LuaStringTextScanner.isInsideUnclosedShortStringOnCurrentLine(
            document.charsSequence,
            lineStartOffset,
            normalizedCaretOffset,
            ProgressManager::checkCanceled
        )
    }

    private fun processImportCompletion(
        project: Project,
        position: PsiElement,
        rawPrefix: String,
        insertion: ArgumentValueInsertion,
    ): Boolean {
        val candidates = XMakeCompletionCandidateCollector.importPathCompletions(project, rawPrefix, position)
        if (candidates.isEmpty()) {
            return false
        }
        insertion.add(candidates)
        return true
    }

    /** The values of one argument of a call. Where the argument is a bare name or still
     *  empty, the names of the scope stay next to them, the ones of the expected type first. */
    private fun addArgumentValueCompletions(
        project: Project,
        context: CompletionContext.ArgumentValue,
        parameters: CompletionParameters,
        place: PsiElement,
        result: CompletionResultSet,
    ) {
        if (!processArgumentValueCompletion(project, context, parameters, place, result)) {
            tryIdentifierCompletion(project, parameters, result, context.semantic)
        }
    }

    /** Argument-position completion: dispatch by the registry semantic. Returns
     *  whether the caret is inside a string literal, where the values are all
     *  there is; elsewhere the argument is a bare name or still empty, and the
     *  values are offered as the Lua strings they become. */
    private fun processArgumentValueCompletion(
        project: Project,
        context: CompletionContext.ArgumentValue,
        parameters: CompletionParameters,
        place: PsiElement,
        result: CompletionResultSet,
    ): Boolean {
        val insertion = ArgumentValueInsertion(result, context)
        when (context.semantic) {
            ArgumentSemantic.ENUM_VALUES -> addEnumValueCompletions(insertion, context, place)

            ArgumentSemantic.MODULE_PATH -> {
                val segment = XMakeModuleCompletionSource.importSegmentPrefix(context.prefix)
                processImportCompletion(project, parameters.position, context.prefix, ArgumentValueInsertion(result, context, segment))
            }

            ArgumentSemantic.POLICY_NAME -> {
                val candidates = XMakeCompletionCandidateCollector.policyNameCompletions(project, context.prefix)
                insertion.add(candidates)
            }

            ArgumentSemantic.FILE_PATH -> {
                val insertion = ArgumentValueInsertion(result, context, context.prefix.replace('\\', '/'))
                val listed = XMakePathCompletionSource.pathCompletions(context)
                if (listed != null) {
                    insertion.add(listed)
                    if (insertion.inString) insertion.stop()
                }
            }

            ArgumentSemantic.INSTANCE_PROPERTIES -> {
                val scope = context.instanceScope
                val action = context.instanceAction
                if (scope == null || action == null) return insertion.inString
                val candidates = XMakeArgumentCatalog.instanceProperties(project, scope, action)
                    .map { XMakeCompletionCandidate.Name(it, scope) }
                insertion.add(candidates)
                if (insertion.inString) insertion.stop()
            }

            ArgumentSemantic.TARGET_NAME,
            ArgumentSemantic.OPTION_NAME,
            ArgumentSemantic.RULE_NAME,
            ArgumentSemantic.PACKAGE_NAME,
            ArgumentSemantic.PLATFORM_NAME,
            ArgumentSemantic.ARCH_NAME,
            ArgumentSemantic.MODE_NAME,
            ArgumentSemantic.TOOLCHAIN_NAME,
            ArgumentSemantic.TOOL_NAME,
            -> addDeclaredNameCompletions(project, insertion, context, place)

            // A boolean or a callback is written as it is, never as a string.
            ArgumentSemantic.BOOLEAN_VALUE, ArgumentSemantic.FUNCTION_VALUE, ArgumentSemantic.NONE ->
                if (insertion.inString) insertion.stop()
        }
        return insertion.inString
    }

    /** The values a documented enum argument takes, the ones the call already uses first. */
    private fun addEnumValueCompletions(
        insertion: ArgumentValueInsertion,
        context: CompletionContext.ArgumentValue,
        place: PsiElement,
    ) {
        val enumValues = context.enumValues ?: return
        val parameter = enumValues.parameter ?: return
        val used = XMakeUsedArgumentValues.collect(
            place,
            context.calleeName,
            context.scopeName,
            context.ordinal,
        )
        val (usedFirst, others) = enumValues.values.partition { it in used }
        val completions: (String) -> List<XMakeCompletionCandidate> = { value ->
            XMakeCompletionCandidateCollector.enumValueCompletions(value, parameter)
        }
        insertion.add(usedFirst.flatMap(completions), USED_ARGUMENT_VALUE_PRIORITY)
        insertion.add(others.flatMap(completions))
        if (insertion.inString) insertion.stop()
    }

    /** Every name argument: what xmake ships for the vocabulary, plus what
     *  the project declares for targets, options, rules and packages. */
    private fun addDeclaredNameCompletions(
        project: Project,
        insertion: ArgumentValueInsertion,
        context: CompletionContext.ArgumentValue,
        place: PsiElement,
    ) {
        val kind = context.semantic.name.removeSuffix("_NAME").lowercase()
        val candidates = XMakeArgumentCatalog.valuesOf(project, place, context.semantic)
            .map { XMakeCompletionCandidate.Name(it, kind) }
        insertion.add(candidates)
        if (insertion.inString) insertion.stop()
    }

    private fun addScopeTableKeyCompletions(context: CompletionContext.ScopeTableKey, result: CompletionResultSet) {
        addCandidates(
            XMakeApiCompletionSource.scopeTableKeyCompletions(
                context.table,
                context.written,
                context.apis,
            ),
            result,
        )
        result.stopHere()
    }

    private fun addOptionTableKeyCompletions(
        project: Project,
        context: CompletionContext.OptionTableKey,
        parameters: CompletionParameters,
        place: PsiElement,
        result: CompletionResultSet,
    ) {
        addCandidates(
            XMakeApiCompletionSource.optionTableKeyCompletions(
                context.calleeName,
                context.written,
                context.options,
            ),
            result,
        )
        val values = context.values
        if (values == null) {
            result.stopHere()
        } else if (!processArgumentValueCompletion(project, values, parameters, place, result)) {
            tryIdentifierCompletion(project, parameters, result)
        }
    }

    private fun addMemberCompletions(
        project: Project,
        parameters: CompletionParameters,
        memberAccess: CompletionContext.MemberAccess,
        result: CompletionResultSet
    ) {
        val receiverPath = memberAccess.receiverPath
        if (receiverPath.isBlank()) {
            return
        }

        val apiContext = CompletionLookupContextResolver.inferLookupView(parameters)
        val place = parameters.originalPosition ?: parameters.position
        val file = completionFileOf(project, parameters.originalFile)
        // Heuristic boundary: use the live document to keep member prefixes correct during incomplete input.
        val accessUnderCaret = LuaMemberAccessTextRecovery.detectMemberAccess(
            parameters.editor.document.text,
            parameters.editor.caretModel.offset
        )
        val memberLookupAnchor = CompletionMemberAccessUnderCaret.lookupAnchor(
            accessUnderCaret,
            place,
            file,
        )
        val memberPrefix = CompletionMemberAccessUnderCaret.memberPrefix(accessUnderCaret, parameters.editor).orEmpty()
        val memberResult = result.withPrefixMatcher(PlainPrefixMatcher(memberPrefix))

        val candidates = when (memberAccess.memberCallKind) {
            MemberCallKind.MODULE_MEMBER ->
                XMakeCompletionCandidateCollector.nestedModuleCompletions(
                    project,
                    memberAccess,
                    apiContext,
                    file,
                    memberLookupAnchor
                )

            MemberCallKind.INSTANCE_METHOD ->
                XMakeCompletionCandidateCollector.instanceMethodCompletions(
                    project,
                    receiverPath,
                    apiContext
                )

            MemberCallKind.UNKNOWN -> emptyList()
        }
        addCandidates(candidates, memberResult)
    }

    private fun tryIdentifierCompletion(
        project: Project,
        parameters: CompletionParameters,
        result: CompletionResultSet,
        expected: ArgumentSemantic = ArgumentSemantic.NONE,
    ) {
        val apiContext = CompletionLookupContextResolver.inferLookupView(parameters)
        val position = parameters.originalPosition ?: parameters.position
        val place = PsiTreeUtil.getParentOfType(position, LuaIdentifier::class.java) ?: position
        val candidates = XMakeCompletionCandidateCollector.normalCompletions(
            project,
            apiContext,
            completionFileOf(project, parameters.originalFile),
            place,
            structuralEntryPrefix = identifierPrefix(parameters)
        )
        // What the argument expects goes ahead of the names that happen to match.
        val keywords = expected.keywords
        val (ofExpectedType, others) = candidates.partition {
            it is XMakeCompletionCandidate.Keyword && it.keyword in keywords
        }
        addCandidates(others, result)
        addCandidates(ofExpectedType, result, priority = ARGUMENT_VALUE_PRIORITY)
    }

    private fun identifierPrefix(parameters: CompletionParameters): String {
        val documentText = parameters.editor.document.text
        val offset = parameters.offset.coerceIn(0, documentText.length)
        var start = offset
        while (start > 0 && isIdentifierPart(documentText[start - 1])) {
            start--
        }
        return documentText.substring(start, offset).substringBefore("IntellijIdeaRulezzz")
    }

    private fun isIdentifierPart(char: Char): Boolean =
        char == '_' || char.isLetterOrDigit()

    private fun addCandidates(
        candidates: List<XMakeCompletionCandidate>,
        result: CompletionResultSet,
        priority: Double? = null,
    ) {
        candidates.forEach { candidate ->
            val element = XMakeLookupElementFactory.completion(candidate)
            result.addElement(priority?.let { PrioritizedLookupElement.withPriority(element, it) } ?: element)
        }
    }
}

/** How a chosen argument value lands, and what the platform matches it against: inside
 *  the string the caret sits in, the typed prefix is the content the candidate replaces;
 *  a bare argument is an expression position, so the value is written as the Lua string
 *  the argument needs, ahead of the names that happen to match it. */
private class ArgumentValueInsertion(
    private val result: CompletionResultSet,
    context: CompletionContext.ArgumentValue,
    typedPrefix: String = context.prefix,
) {
    val inString: Boolean = context.inStringLiteral

    /** The result the platform matches the candidates against: inside the string it
     *  carries the typed text as the prefix. */
    private val matching: CompletionResultSet =
        if (inString) result.withTypedText(typedPrefix) else result

    fun add(candidates: List<XMakeCompletionCandidate>, priority: Double? = null) {
        candidates.forEach { candidate ->
            val element = XMakeLookupElementFactory.completion(candidate)
            val value = when {
                !inString -> PrioritizedLookupElement.withPriority(
                    XMakeLookupElementFactory.asLuaString(element),
                    priority ?: ARGUMENT_VALUE_PRIORITY,
                )

                priority != null -> PrioritizedLookupElement.withPriority(element, priority)
                else -> element
            }
            matching.addElement(value)
        }
    }

    /** Nothing may follow the values inside a string. */
    fun stop() {
        result.stopHere()
    }
}

/**
 * A string argument carries the text typed before the caret as its own prefix:
 * the platform matches on it, narrows while the user keeps typing, and replaces
 * exactly that text when a candidate is chosen.
 */
private fun CompletionResultSet.withTypedText(prefix: String): CompletionResultSet =
    withPrefixMatcher(PlainPrefixMatcher(prefix, /* prefixMatchesOnly = */ true))

private const val ARGUMENT_VALUE_PRIORITY = 100.0
private const val USED_ARGUMENT_VALUE_PRIORITY = 101.0
