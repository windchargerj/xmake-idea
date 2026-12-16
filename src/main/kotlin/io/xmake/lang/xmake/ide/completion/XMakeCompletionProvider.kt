package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionProvider
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.PlainPrefixMatcher
import com.intellij.codeInsight.completion.PrioritizedLookupElement
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbService
import com.intellij.util.ProcessingContext
import io.xmake.lang.xmake.analysis.arguments.ArgumentRole
import io.xmake.lang.xmake.ide.completion.candidates.XMakeApiCompletionSource
import io.xmake.lang.xmake.ide.completion.candidates.XMakeArgumentCompletionSource
import io.xmake.lang.xmake.ide.completion.candidates.XMakeCompletionCandidate
import io.xmake.lang.xmake.ide.completion.candidates.XMakeIdentifierCompletionSource
import io.xmake.lang.xmake.ide.completion.candidates.XMakeModuleCompletionSource
import io.xmake.lang.xmake.ide.completion.candidates.XMakePathCompletionSource
import io.xmake.lang.xmake.ide.completion.candidates.XMakePolicyCompletionSource
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.context.CompletionSyntaxContext
import io.xmake.lang.xmake.ide.completion.lookup.XMakeLookupElementFactory
import io.xmake.lang.xmake.ide.completion.site.CompletionSite

class XMakeCompletionProvider : CompletionProvider<CompletionParameters>() {

    override fun addCompletions(
        parameters: CompletionParameters,
        context: ProcessingContext,
        result: CompletionResultSet
    ) {
        ProgressManager.checkCanceled()

        val site = CompletionSite.from(parameters) ?: return
        if (CompletionSyntaxContext.isInsideComment(site)) return

        val request = CompletionRequest(site, result)
        if (DumbService.getInstance(site.project).isDumb) {
            request.completeDuringIndexing()
        } else {
            request.complete()
        }
    }
}

private class CompletionRequest(
    private val site: CompletionSite,
    private val result: CompletionResultSet,
) {
    private val project = site.project

    fun complete() {
        when (val context = CompletionContextDetector.detect(site)) {
            CompletionContext.Unknown -> Unit
            CompletionContext.Identifier -> addIdentifiers()
            is CompletionContext.GotoLabel -> {
                result.addCandidates(context.labels.map(XMakeCompletionCandidate::Label))
                result.stopHere()
            }
            is CompletionContext.MemberAccess -> addMembers(context)
            is CompletionContext.ArgumentValue -> completeArgument(context)
            is CompletionContext.ScopeTableKey -> {
                val keys = XMakeApiCompletionSource.scopeTableKeyCompletions(context.table, context.written, context.apis)
                result.addCandidates(keys)
                result.stopHere()
            }
            is CompletionContext.OptionTableKey -> addOptionKeys(context)
        }
    }

    fun completeDuringIndexing() {
        if (CompletionSyntaxContext.isInsideStringDuringIndexing(site)) return
        // Suppress word completion after a separator even when we cannot offer members.
        if (!site.hasMemberSeparator) {
            result.addCandidates(XMakeIdentifierCompletionSource.luaKeywordCompletions())
        }
        result.stopHere()
    }

    private fun addOptionKeys(context: CompletionContext.OptionTableKey) {
        val keys = XMakeApiCompletionSource.optionTableKeyCompletions(context.calleeName, context.written, context.options)
        result.addCandidates(keys)

        // A table without keyed fields may still be an array of argument values.
        val values = context.arrayValue ?: return result.stopHere()
        completeArgument(values, expectedRole = ArgumentRole.NONE)
    }

    private fun completeArgument(
        context: CompletionContext.ArgumentValue,
        expectedRole: ArgumentRole = context.role,
    ) {
        addArgumentValues(context)
        if (!context.inStringLiteral) addIdentifiers(expectedRole)
    }

    private fun addArgumentValues(context: CompletionContext.ArgumentValue) {
        val inString = context.inStringLiteral
        val matching = if (inString) result.withPrefixMatcher(PlainPrefixMatcher(context.matchingPrefix(), true)) else result
        fun add(candidates: List<XMakeCompletionCandidate>, priority: Double? = null) {
            val effectivePriority = priority ?: if (inString) null else ARGUMENT_VALUE_PRIORITY
            matching.addCandidates(candidates, effectivePriority, quote = !inString)
        }

        when (context.role) {
            ArgumentRole.MODULE_PATH -> {
                add(XMakeModuleCompletionSource.importPathCompletions(project, context.prefix, site.importPathPosition))
                return
            }
            ArgumentRole.POLICY_NAME -> {
                add(XMakePolicyCompletionSource.policyNameCompletions(project, context.prefix))
                return
            }
            ArgumentRole.FILE_PATH -> add(XMakePathCompletionSource.pathCompletions(context) ?: return)
            ArgumentRole.INSTANCE_PROPERTIES -> add(
                XMakeArgumentCompletionSource.instancePropertyCompletions(project, checkNotNull(context.instanceProperty))
            )
            ArgumentRole.ENUM_VALUES -> {
                val (used, others) = XMakeArgumentCompletionSource.enumValueCompletions(site, context) ?: return
                add(used, USED_ARGUMENT_VALUE_PRIORITY)
                add(others)
            }
            ArgumentRole.TARGET_NAME,
            ArgumentRole.OPTION_NAME,
            ArgumentRole.RULE_NAME,
            ArgumentRole.PACKAGE_NAME,
            ArgumentRole.PLATFORM_NAME,
            ArgumentRole.ARCH_NAME,
            ArgumentRole.MODE_NAME,
            ArgumentRole.TOOLCHAIN_NAME,
            ArgumentRole.TOOL_NAME,
            -> add(XMakeArgumentCompletionSource.nameCompletions(site, context.role))

            // Booleans and callbacks come from Lua keyword completion.
            ArgumentRole.BOOLEAN_VALUE, ArgumentRole.FUNCTION_VALUE, ArgumentRole.NONE -> Unit
        }
        if (inString) result.stopHere()
    }

    private fun addMembers(memberAccess: CompletionContext.MemberAccess) {
        val candidates = when (memberAccess) {
            is CompletionContext.MemberAccess.Module -> XMakeModuleCompletionSource.nestedModuleCompletions(
                project, memberAccess, site.completionView, site.originalXMakeFile, site.receiverAnchor,
            )
            is CompletionContext.MemberAccess.Instance -> XMakeApiCompletionSource.instanceMethodCompletions(
                project, memberAccess.type, XMakeApiCompletionSource.instanceCompletionView(site.completionView),
            )
        }
        result.withPrefixMatcher(PlainPrefixMatcher(site.memberPrefix)).addCandidates(candidates)
    }

    private fun addIdentifiers(expectedRole: ArgumentRole = ArgumentRole.NONE) {
        val candidates = XMakeIdentifierCompletionSource.identifierCompletions(
            project,
            site.completionView,
            site.originalXMakeFile,
            site.identifier,
            structuralEntryPrefix = site.identifierPrefix,
        )
        val keywords = expectedRole.keywords
        if (keywords.isEmpty()) return result.addCandidates(candidates)

        val (ofExpectedType, others) = candidates.partition {
            it is XMakeCompletionCandidate.Keyword && it.keyword in keywords
        }
        result.addCandidates(others)
        result.addCandidates(ofExpectedType, priority = ARGUMENT_VALUE_PRIORITY)
    }
}

// The matcher also determines how much of the typed text the platform replaces.
private fun CompletionContext.ArgumentValue.matchingPrefix(): String =
    when (role) {
        ArgumentRole.MODULE_PATH -> XMakeModuleCompletionSource.importSegmentPrefix(prefix)
        ArgumentRole.FILE_PATH -> prefix.replace('\\', '/')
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
