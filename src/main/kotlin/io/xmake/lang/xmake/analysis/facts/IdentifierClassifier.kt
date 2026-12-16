package io.xmake.lang.xmake.analysis.facts

import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.NameResolutionIssue
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierApiResolver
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
        val binding = LuaNameVisibility.resolveBinding(
            element,
            includeEnvironment = apiContext.includesEnvironmentBindings,
        )
        if (LuaIdentifierRoles.isFunctionCall(element)) {
            val global = XMakeVisibleOverlaySymbolResolver.descriptionGlobalDeclaration(element, apiContext)
            if (global != null && LuaIdentifierRoles.isFunctionDeclarationName(global)) {
                return classified(LuaHostIdentifierClassification.FUNCTION_CALL)
            }

            if (binding == null && apiResolver.isUnresolvedCall()) {
                return nameIssue(NameResolutionIssue.UNRESOLVED_FUNCTION)
            }
        }

        if (LuaIdentifierRoles.isTableKey(element)) return classified(LuaHostIdentifierClassification.TABLE_KEY)
        if (LuaIdentifierRoles.isTableFieldAccess(element)) return classified(LuaHostIdentifierClassification.TABLE_FIELD)
        if (binding != null) return classifyBinding(binding)
        if (!LuaIdentifierRoles.isUnresolvedVariableCandidate(element)) return unclassified()

        // A description global can be visible even without a physical declaration.
        if (XMakeVisibleOverlaySymbolResolver.hasDescriptionGlobal(element, apiContext) ||
            XMakeVisibleOverlaySymbolResolver.resolve(element, apiContext) != null
        ) {
            return unclassified()
        }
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
