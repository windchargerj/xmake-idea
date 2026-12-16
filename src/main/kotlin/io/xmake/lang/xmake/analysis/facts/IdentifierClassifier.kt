package io.xmake.lang.xmake.analysis.facts

import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.analysis.calls.isNestedCallQualifier
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.NameResolutionIssue
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierApiResolver
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.analysis.validation.identifier.shouldSkipDescriptionChecks

internal class IdentifierClassifier(private val element: LuaIdentifier) {
    private val apiContext = LookupContext.forIdentifier(element)
    private val call = CallClassifier.classify(element, apiContext)
    private val apiResolver = IdentifierApiResolver(element, apiContext)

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

            element.isNestedCallQualifier ->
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
        if (LuaIdentifierRoles.isFunctionCall(element)) {
            val global = XMakeVisibleOverlaySymbolResolver.descriptionGlobalDeclaration(element, apiContext)
            if (global != null && LuaIdentifierRoles.isFunctionDeclarationName(global)) {
                return classified(LuaHostIdentifierClassification.FUNCTION_CALL)
            }

            if (apiResolver.isUnresolvedCall()) {
                val binding = LuaNameVisibility.resolveBinding(
                    element,
                    includeEnvironment = apiContext.includesEnvironmentBindings,
                )
                if (binding == null) {
                    return nameIssue(NameResolutionIssue.UNRESOLVED_FUNCTION)
                }
            }
        }

        return when {
            LuaIdentifierRoles.isTableKey(element) ->
                classified(LuaHostIdentifierClassification.TABLE_KEY)

            LuaIdentifierRoles.isTableFieldAccess(element) ->
                classified(LuaHostIdentifierClassification.TABLE_FIELD)

            else -> classifyName()
        }
    }

    private fun classifyName(): IdentifierFacts {
        val binding = LuaNameVisibility.resolveBinding(
            element,
            includeEnvironment = apiContext.includesEnvironmentBindings,
        )
        val hasSyntheticDeclaration = XMakeVisibleOverlaySymbolResolver.hasSyntheticDeclaration(element, apiContext)
        val visibleSymbol = VisibleSymbolResolver.resolve(element, apiContext)
        val inferredType = IdentifierTypeInference.inferType(element, apiContext)

        return when {
            binding != null ->
                classifyBinding(binding)

            hasSyntheticDeclaration ||
                    XMakeVisibleOverlaySymbolResolver.hasDescriptionGlobal(element, apiContext) ||
                    visibleSymbol != null ->
                unclassified()

            inferredType is XMakeType.Module || inferredType is XMakeType.Instance ->
                unclassified()

            LuaIdentifierRoles.isUnresolvedVariableCandidate(element) ->
                nameIssue(NameResolutionIssue.UNRESOLVED_VARIABLE)

            apiResolver.isUnresolvedCall() ->
                nameIssue(NameResolutionIssue.UNRESOLVED_FUNCTION)

            else -> unclassified()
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
        if (issue == NameResolutionIssue.UNRESOLVED_FUNCTION && isUnknownRootCallInUnloadedDescription()) {
            return unclassified()
        }
        return IdentifierFacts(null, nameIssue = issue, call = call)
    }

    private fun isUnknownRootCallInUnloadedDescription(): Boolean {
        val api = element.project.xmakeApi
        if (api.isProjectDescriptionLoaded == true) return false
        if (LuaMemberAccessDetector.findDirectMemberAccess(element) != null) return false
        if (api.findByName(element.name).isNotEmpty()) return false
        return apiContext.scopes().any { it.isDescription }
    }
}
