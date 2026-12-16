package io.xmake.lang.xmake.analysis.identifiers

import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability.Availability
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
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
    private val apiContext = LookupContext.forIdentifier(element)
    private val apiResolver = IdentifierResolution(element, apiContext)
    private val call = CallClassifier.classify(element, apiContext, apiResolver)

    fun classify(): IdentifierFacts {
        return when {
            LuaIdentifierRoles.hasFunctionDefinitionParent(element) || LuaIdentifierRoles.isFunctionDeclarationName(element) ->
                classified(LuaIdentifierKind.FUNCTION_DECLARATION)

            LuaIdentifierRoles.isLabel(element) || LuaIdentifierRoles.isGotoLabelReference(element) ->
                classified(LuaIdentifierKind.LABEL)

            LuaIdentifierRoles.isLocalVariable(element) ->
                classified(LuaIdentifierKind.LOCAL_VARIABLE)

            LuaIdentifierRoles.isParameter(element) ->
                classified(LuaIdentifierKind.PARAMETER)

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
        if (LuaIdentifierRoles.isTableKey(element)) return classified(LuaIdentifierKind.TABLE_KEY)
        val symbol = apiResolver.visibleSymbol
        if (symbol is VisibleSymbol.LuaBinding) return classifyBinding(symbol.declaration)
        if (apiResolver.isUnresolvedCall()) return nameIssue(NameResolutionIssue.UNRESOLVED_FUNCTION)
        if (LuaIdentifierRoles.isTableFieldAccess(element)) return classified(LuaIdentifierKind.TABLE_FIELD)
        if (symbol != null || !LuaIdentifierRoles.isUnresolvedVariableCandidate(element)) return unclassified()

        return when (IdentifierTypeInference.inferType(element, apiContext)) {
            is XMakeType.Module, is XMakeType.Instance -> unclassified()
            else -> nameIssue(NameResolutionIssue.UNRESOLVED_VARIABLE)
        }
    }

    private fun classifyBinding(binding: LuaIdentifier): IdentifierFacts {
        return when {
            LuaIdentifierRoles.isLabel(binding) ->
                classified(LuaIdentifierKind.LABEL)

            LuaIdentifierRoles.isParameter(binding) -> classified(LuaIdentifierKind.PARAMETER)

            LuaIdentifierRoles.isLocalVariable(binding) -> classified(LuaIdentifierKind.LOCAL_VARIABLE)

            else -> unclassified()
        }
    }

    private fun classified(kind: IdentifierKind): IdentifierFacts =
        IdentifierFacts(kind, call = call)

    private fun unclassified(): IdentifierFacts = IdentifierFacts(null, call = call)

    private fun nameIssue(issue: NameResolutionIssue): IdentifierFacts {
        // Missing catalog or project data can make valid names look unresolved.
        if (element.containingFile?.let(::shouldSkipDescriptionChecks) == true) return unclassified()
        if (!element.project.xmakeAnalysis.catalog.isRuntimeCatalogReady) return unclassified()
        if (apiContext is ApiLookupView.UnknownCallers) return unclassified()
        if (issue == NameResolutionIssue.UNRESOLVED_FUNCTION && isInconclusivePlainCall()) {
            return unclassified()
        }
        return IdentifierFacts(null, nameIssue = issue, call = call)
    }

    private fun isInconclusivePlainCall(): Boolean {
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
        if (api.isProjectDescriptionLoaded == true && DescriptionProjects.usesProjectCatalog(element)) return false
        return apiContext.anyScope { it.isDescription }
    }
}
