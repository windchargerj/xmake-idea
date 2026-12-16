package io.xmake.lang.xmake.analysis.facts

import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.NameResolutionIssue
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability.Availability
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierApiResolver
import io.xmake.lang.xmake.analysis.resolution.identifier.isUnqualifiedApi
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.analysis.validation.identifier.shouldSkipDescriptionChecks

internal class IdentifierClassifier(private val element: LuaIdentifier) {
    private val apiContext = LookupContext.forIdentifier(element)
    private val apiResolver = IdentifierApiResolver(element, apiContext)
    private val call = CallClassifier.classify(element, apiContext, apiResolver)

    fun classify(): IdentifierFacts {
        return when {
            LuaIdentifierRoles.hasFunctionDefinitionParent(element) || LuaIdentifierRoles.isFunctionDeclarationName(element) ->
                classified(LuaHostIdentifierClassification.FUNCTION_DECLARATION)

            LuaIdentifierRoles.isLabel(element) || LuaIdentifierRoles.isGotoLabelReference(element) ->
                classified(LuaHostIdentifierClassification.LABEL)

            LuaIdentifierRoles.isLocalVariable(element) ->
                classified(LuaHostIdentifierClassification.LOCAL_VARIABLE)

            LuaIdentifierRoles.isParameter(element) ->
                classified(LuaHostIdentifierClassification.PARAMETER)

            apiResolver.isNestedCallQualifier ->
                if (apiResolver.isUnresolvedNestedQualifier()) {
                    nameIssue(NameResolutionIssue.UNRESOLVED_VARIABLE)
                } else {
                    unclassified()
                }

            call?.isFromStablePsi == true -> classified(call.kind)

            call != null ->
                unclassified()

            else -> classifyReference()
        }
    }

    private fun classifyReference(): IdentifierFacts {
        if (LuaIdentifierRoles.isTableKey(element)) return classified(LuaHostIdentifierClassification.TABLE_KEY)
        val symbol = apiResolver.visibleSymbol
        if (symbol is VisibleSymbol.LuaBinding) return classifyBinding(symbol.declaration)
        if (apiResolver.isUnresolvedCall()) return nameIssue(NameResolutionIssue.UNRESOLVED_FUNCTION)
        if (LuaIdentifierRoles.isTableFieldAccess(element)) return classified(LuaHostIdentifierClassification.TABLE_FIELD)
        if (symbol != null || !LuaIdentifierRoles.isUnresolvedVariableCandidate(element)) return unclassified()

        return when (IdentifierTypeInference.inferType(element, apiContext)) {
            is XMakeType.Module, is XMakeType.Instance -> unclassified()
            else -> nameIssue(NameResolutionIssue.UNRESOLVED_VARIABLE)
        }
    }

    private fun classifyBinding(binding: LuaIdentifier): IdentifierFacts {
        return when {
            LuaIdentifierRoles.isLabel(binding) ->
                classified(LuaHostIdentifierClassification.LABEL)

            LuaIdentifierRoles.isParameter(binding) -> classified(LuaHostIdentifierClassification.PARAMETER)

            LuaIdentifierRoles.isLocalVariable(binding) -> classified(LuaHostIdentifierClassification.LOCAL_VARIABLE)

            else -> unclassified()
        }
    }

    private fun classified(kind: IdentifierClassificationKind): IdentifierFacts =
        IdentifierFacts(kind, call = call)

    private fun unclassified(): IdentifierFacts = IdentifierFacts(null, call = call)

    private fun nameIssue(issue: NameResolutionIssue): IdentifierFacts {
        // Missing catalog or project data can make valid names look unresolved.
        if (element.containingFile?.let(::shouldSkipDescriptionChecks) == true) return unclassified()
        if (!element.project.xmakeApi.isRuntimeCatalogReady) return unclassified()
        if (apiContext is ApiLookupView.UnknownCallers) return unclassified()
        if (issue == NameResolutionIssue.UNRESOLVED_FUNCTION && isInconclusivePlainCall()) {
            return unclassified()
        }
        return IdentifierFacts(null, nameIssue = issue, call = call)
    }

    private fun isInconclusivePlainCall(): Boolean {
        // A same-named catalog entry cannot explain a failed lookup on a different receiver.
        if (LuaIdentifierRoles.isMemberName(element)) return false
        val api = element.project.xmakeApi
        val models = api.findByName(element.name)
        if (models.isNotEmpty()) {
            return models.any {
                it.isUnqualifiedApi &&
                    ApiContextualAvailability.availabilityOf(it, apiContext) == Availability.UNKNOWN
            }
        }
        if (api.isProjectDescriptionLoaded == true && DescriptionProjects.usesProjectCatalog(element)) return false
        return apiContext.anyScope { it.isDescription }
    }
}
