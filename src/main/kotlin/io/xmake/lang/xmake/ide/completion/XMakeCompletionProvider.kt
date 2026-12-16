package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionProvider
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.PlainPrefixMatcher
import com.intellij.codeInsight.completion.PrioritizedLookupElement
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.ProcessingContext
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
import io.xmake.lang.xmake.ide.completion.candidates.XMakePolicyCompletionSource
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.context.CompletionSyntaxContext
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.ide.completion.lookup.XMakeLookupElementFactory
import io.xmake.lang.xmake.ide.completion.member.CompletionMemberAccessUnderCaret

class XMakeCompletionProvider : CompletionProvider<CompletionParameters>() {

    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet
    ) {
        ProgressManager.checkCanceled()

        val project = parameters.editor.project ?: return
        val request = CompletionRequest(project, parameters, result)
        if (DumbService.getInstance(project).isDumb) {
            request.completeDuringIndexing()
        } else {
            request.complete()
        }
    }
}

private class CompletionRequest(
    private val project: Project,
    private val parameters: CompletionParameters,
    private val result: CompletionResultSet,
) {
    private val place = parameters.originalPosition ?: parameters.position

    fun complete() {
        if (CompletionSyntaxContext.isInsideComment(parameters)) return

        val labels = LuaCompletionCandidateSource.labelsAfterGoto(place)
        if (labels != null) {
            result.addCandidates(labels.map(XMakeCompletionCandidate::Label))
            result.stopHere()
            return
        }

        val context = CompletionContextDetector.detect(parameters)
        if (CompletionSyntaxContext.isInsideStringLiteral(place) && context !is CompletionContext.ArgumentValue) return

        when (context) {
            CompletionContext.Unknown -> Unit
            CompletionContext.Identifier -> {
                if (!CompletionSyntaxContext.isInsideTableConstructor(place) ||
                    CompletionSyntaxContext.shouldAllowIdentifierCompletionInTable(place)
                ) {
                    addIdentifiers()
                }
            }
            is CompletionContext.MemberAccess -> addMembers(context)
            is CompletionContext.ArgumentValue -> {
                addArgumentValues(context)
                if (!context.inStringLiteral) addIdentifiers(context.semantic)
            }
            is CompletionContext.ScopeTableKey -> {
                val keys = XMakeApiCompletionSource.scopeTableKeyCompletions(context.table, context.written, context.apis)
                result.addCandidates(keys)
                result.stopHere()
            }
            is CompletionContext.OptionTableKey -> addOptionKeys(context)
        }
    }

    fun completeDuringIndexing() {
        val caretOffset = parameters.editor.caretModel.offset
        val documentText = parameters.editor.document.text
        if (CompletionSyntaxContext.isInsideComment(parameters) ||
            CompletionSyntaxContext.isInsideStringLiteral(place) ||
            LuaStringTextScanner.isInsideLongBracketString(documentText, caretOffset, ProgressManager::checkCanceled) ||
            isInsideUnclosedShortStringOnCurrentLine(caretOffset)
        ) {
            return
        }
        // Suppress word completion after a separator even when we cannot offer members.
        if (LuaMemberAccessTextRecovery.detectMemberAccessSyntax(documentText, caretOffset) == null) {
            result.addCandidates(XMakeCompletionCandidateCollector.luaKeywordCompletions())
        }
        result.stopHere()
    }

    private fun isInsideUnclosedShortStringOnCurrentLine(caretOffset: Int): Boolean {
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

    private fun addOptionKeys(context: CompletionContext.OptionTableKey) {
        val keys = XMakeApiCompletionSource.optionTableKeyCompletions(context.calleeName, context.written, context.options)
        result.addCandidates(keys)

        // A table without keyed fields may still be an array of argument values.
        val values = context.values
        if (values == null) {
            result.stopHere()
            return
        }
        addArgumentValues(values)
        if (!values.inStringLiteral) addIdentifiers()
    }

    private fun addArgumentValues(context: CompletionContext.ArgumentValue) {
        val inString = context.inStringLiteral
        val matching = if (inString) result.withPrefixMatcher(PlainPrefixMatcher(context.matchingPrefix(), true)) else result
        fun add(candidates: List<XMakeCompletionCandidate>, priority: Double? = null) {
            val effectivePriority = priority ?: if (inString) null else ARGUMENT_VALUE_PRIORITY
            matching.addCandidates(candidates, effectivePriority, quote = !inString)
        }

        when (context.semantic) {
            ArgumentSemantic.MODULE_PATH -> {
                add(XMakeModuleCompletionSource.importPathCompletions(project, context.prefix, parameters.position))
                return
            }
            ArgumentSemantic.POLICY_NAME -> {
                add(XMakePolicyCompletionSource.policyNameCompletions(project, context.prefix))
                return
            }
            ArgumentSemantic.FILE_PATH -> add(XMakePathCompletionSource.pathCompletions(context) ?: return)
            ArgumentSemantic.INSTANCE_PROPERTIES -> {
                val (scope, action) = checkNotNull(context.instanceProperty)
                val properties = XMakeArgumentCatalog.instanceProperties(project, scope, action)
                add(properties.map { XMakeCompletionCandidate.Name(it, scope) })
            }
            ArgumentSemantic.ENUM_VALUES -> {
                val choices = context.enumValues ?: return
                val parameter = choices.parameter ?: return
                val used = XMakeUsedArgumentValues.collect(place, context.calleeName, context.scopeName, context.ordinal)
                val (usedFirst, others) = choices.values.partition { it in used }
                fun candidate(value: String) = XMakeCompletionCandidate.EnumValue(value, parameter)
                add(usedFirst.map(::candidate), USED_ARGUMENT_VALUE_PRIORITY)
                add(others.map(::candidate))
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
            -> add(declaredNames(context))

            // Booleans and callbacks come from Lua keyword completion.
            ArgumentSemantic.BOOLEAN_VALUE, ArgumentSemantic.FUNCTION_VALUE, ArgumentSemantic.NONE -> Unit
        }
        if (inString) result.stopHere()
    }

    private fun declaredNames(context: CompletionContext.ArgumentValue): List<XMakeCompletionCandidate> {
        val kind = context.semantic.name.removeSuffix("_NAME").lowercase()
        val allValues = XMakeArgumentCatalog.valuesOf(project, place, context.semantic)
        val apiContext = CompletionLookupContextResolver.inferLookupView(parameters)
        val values = XMakeCompletionCandidateCollector.visibleDeclaredNameValues(
            place = place,
            semantic = context.semantic,
            apiContext = apiContext,
            allValues = allValues,
        )
        return values.map { XMakeCompletionCandidate.Name(it, kind) }
    }

    private fun addMembers(memberAccess: CompletionContext.MemberAccess) {
        val receiverPath = memberAccess.receiverPath
        if (receiverPath.isBlank()) {
            return
        }

        val apiContext = CompletionLookupContextResolver.inferLookupView(parameters)
        val file = completionFileOf(project, parameters.originalFile)
        // The live prefix may be ahead of the last PSI update.
        val accessUnderCaret = LuaMemberAccessTextRecovery.detectMemberAccess(
            parameters.editor.document.text,
            parameters.editor.caretModel.offset
        )
        val anchor = CompletionMemberAccessUnderCaret.lookupAnchor(accessUnderCaret, place, file)
        val prefix = CompletionMemberAccessUnderCaret.memberPrefix(accessUnderCaret, parameters.editor).orEmpty()
        val memberResult = result.withPrefixMatcher(PlainPrefixMatcher(prefix))

        val candidates = when (memberAccess.memberCallKind) {
            MemberCallKind.MODULE_MEMBER ->
                XMakeModuleCompletionSource.nestedModuleCompletions(project, memberAccess, apiContext, file, anchor)
            MemberCallKind.INSTANCE_METHOD ->
                XMakeApiCompletionSource.instanceMethodCompletions(
                    project, receiverPath, XMakeApiCompletionSource.instanceCompletionView(apiContext)
                )
            MemberCallKind.UNKNOWN -> emptyList()
        }
        memberResult.addCandidates(candidates)
    }

    private fun addIdentifiers(expected: ArgumentSemantic = ArgumentSemantic.NONE) {
        val apiContext = CompletionLookupContextResolver.inferLookupView(parameters)
        val identifier = PsiTreeUtil.getParentOfType(place, LuaIdentifier::class.java) ?: place
        val candidates = XMakeCompletionCandidateCollector.normalCompletions(
            project,
            apiContext,
            completionFileOf(project, parameters.originalFile),
            identifier,
            structuralEntryPrefix = identifierPrefix()
        )
        val keywords = expected.keywords
        val (ofExpectedType, others) = candidates.partition {
            it is XMakeCompletionCandidate.Keyword && it.keyword in keywords
        }
        result.addCandidates(others)
        result.addCandidates(ofExpectedType, priority = ARGUMENT_VALUE_PRIORITY)
    }

    private fun identifierPrefix(): String {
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
}

// The matcher also determines how much of the typed text the platform replaces.
private fun CompletionContext.ArgumentValue.matchingPrefix(): String =
    when (semantic) {
        ArgumentSemantic.MODULE_PATH -> XMakeModuleCompletionSource.importSegmentPrefix(prefix)
        ArgumentSemantic.FILE_PATH -> prefix.replace('\\', '/')
        else -> prefix
    }

private fun CompletionResultSet.addCandidates(
    candidates: List<XMakeCompletionCandidate>,
    priority: Double? = null,
    quote: Boolean = false,
) {
    for (candidate in candidates) {
        val item = XMakeLookupElementFactory.completion(candidate)
        val element = if (quote) XMakeLookupElementFactory.asLuaString(item) else item
        addElement(if (priority == null) element else PrioritizedLookupElement.withPriority(element, priority))
    }
}

private const val ARGUMENT_VALUE_PRIORITY = 100.0
private const val USED_ARGUMENT_VALUE_PRIORITY = 101.0
