package io.xmake.lang.xmake.analysis.identifiers

import io.xmake.lang.lua.analysis.calls.LuaCallSyntax
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability.Availability
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.classification.IdentifierClassification
import io.xmake.lang.xmake.analysis.names.classification.LuaIdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.NameResolutionIssue
import io.xmake.lang.xmake.analysis.names.isUnqualifiedApi
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.analysis.validation.identifier.shouldSkipDescriptionChecks

internal class IdentifierClassifier(private val element: LuaIdentifier) {
    fun classify(): IdentifierFacts {
        explicitLuaRole()?.let { return IdentifierFacts(it) }

        val context = LookupContext.forIdentifier(element)
        val resolution = IdentifierResolution(element, context)
        // Only the root of a.b.c() is a variable reference.
        if (resolution.callSyntax == LuaCallSyntax.Qualifier) return IdentifierFacts(null)
        if (resolution.callSyntax == LuaCallSyntax.ReceiverRoot) {
            val issue = if (resolution.isUnresolvedReceiverRoot()) {
                reportableIssue(NameResolutionIssue.UNRESOLVED_VARIABLE, context)
            } else null
            return IdentifierFacts(issue)
        }

        val classification = CallClassifier.classify(element, context, resolution)
            ?: classifyReference(resolution, context)
        val apiCallContext = context.takeIf { isPlainApiCall(resolution) }
        return IdentifierFacts(classification, apiCallContext)
    }

    private fun explicitLuaRole(): LuaIdentifierKind? = when {
        LuaIdentifierRoles.hasFunctionDefinitionParent(element) || LuaIdentifierRoles.isFunctionDeclarationName(element) ->
            LuaIdentifierKind.FUNCTION_DECLARATION
        LuaIdentifierRoles.isLabel(element) || LuaIdentifierRoles.isGotoLabelReference(element) -> LuaIdentifierKind.LABEL
        LuaIdentifierRoles.isLocalVariable(element) -> LuaIdentifierKind.LOCAL_VARIABLE
        LuaIdentifierRoles.isParameter(element) -> LuaIdentifierKind.PARAMETER
        LuaIdentifierRoles.isTableKey(element) -> LuaIdentifierKind.TABLE_KEY
        else -> null
    }

    private fun isPlainApiCall(resolution: IdentifierResolution): Boolean {
        if (resolution.callSyntax != LuaCallSyntax.PlainCall) return false
        // A restricted API may have no visible binding. A Lua or imported binding takes precedence.
        return when (resolution.visibleSymbol) {
            null, is VisibleSymbol.BuiltinApi -> true
            else -> false
        }
    }

    private fun classifyReference(resolution: IdentifierResolution, context: ApiLookupView): IdentifierClassification? {
        val symbol = resolution.visibleSymbol
        if (symbol is VisibleSymbol.LuaBinding) return classifyBinding(symbol.declaration)
        if (resolution.isUnresolvedCall()) return reportableIssue(NameResolutionIssue.UNRESOLVED_FUNCTION, context)
        if (LuaIdentifierRoles.isTableFieldAccess(element)) return LuaIdentifierKind.TABLE_FIELD
        if (symbol != null || !LuaIdentifierRoles.isUnresolvedVariableCandidate(element)) return null

        return when (IdentifierTypeInference.inferType(element, context)) {
            is XMakeType.Module, is XMakeType.Instance -> null
            else -> reportableIssue(NameResolutionIssue.UNRESOLVED_VARIABLE, context)
        }
    }

    private fun classifyBinding(binding: LuaIdentifier): LuaIdentifierKind? = when {
        LuaIdentifierRoles.isLabel(binding) -> LuaIdentifierKind.LABEL
        LuaIdentifierRoles.isParameter(binding) -> LuaIdentifierKind.PARAMETER
        LuaIdentifierRoles.isLocalVariable(binding) -> LuaIdentifierKind.LOCAL_VARIABLE
        else -> null
    }

    private fun reportableIssue(issue: NameResolutionIssue, context: ApiLookupView): NameResolutionIssue? {
        // Missing catalog or project data can make valid names look unresolved.
        if (element.containingFile?.let(::shouldSkipDescriptionChecks) == true) return null
        if (!element.project.xmakeAnalysis.catalog.isRuntimeCatalogReady) return null
        if (context is ApiLookupView.UnknownCallers) return null
        if (issue == NameResolutionIssue.UNRESOLVED_FUNCTION && isInconclusivePlainCall(context)) return null
        return issue
    }

    private fun isInconclusivePlainCall(apiContext: ApiLookupView): Boolean {
        // A same-named catalog entry cannot explain a failed lookup on a different receiver.
        if (LuaIdentifierRoles.isMemberName(element)) return false
        val api = element.project.xmakeAnalysis.catalog
        val models = api.findByName(element.name)
        if (models.isNotEmpty()) {
            return models.any {
                it.isUnqualifiedApi &&
                    ApiContextualAvailability.availabilityOf(it, apiContext) == Availability.UNKNOWN
            }
        }
        if (DescriptionProjects.runtimeEnvironment(element)?.projectDescriptionLoaded == true) return false
        return apiContext.anyScope { it.isDescription }
    }
}
