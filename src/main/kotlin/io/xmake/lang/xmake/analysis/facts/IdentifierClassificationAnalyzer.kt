package io.xmake.lang.xmake.analysis.facts

import io.xmake.lang.lua.analysis.LuaNameVisibilityResolver
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.analysis.calls.isNestedCallQualifier
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysis
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationResult
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierResolutionStatus
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.identifier.XMakeIdentifierResolver
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.analysis.validation.identifier.UnjudgedDescriptionFiles

internal object IdentifierClassificationAnalyzer {

    /** [callableInfo] is what the call analysis found for [element]: null when it is no call. */
    fun classify(
        element: LuaIdentifier,
        callableInfo: CallAnalysis?
    ): IdentifierClassificationResult {
        val result = classifyWithCatalog(element, callableInfo)
        // An unresolved name is one no declaration and no catalog entry answers. Without the
        // runtime catalog that second half is unknown for every API and builtin module name,
        // and in a file the IDE cannot judge as a description it stays unknown.
        return when {
            !result.resolutionStatus.isUnresolved -> result
            element.containingFile?.let(UnjudgedDescriptionFiles::holds) == true -> IdentifierClassificationResult.neutral()
            !element.project.xmakeApi.isRuntimeCatalogReady -> IdentifierClassificationResult.neutral()
            isUnknownRootCallInUnloadedDescription(element, result) -> IdentifierClassificationResult.neutral()
            else -> result
        }
    }

    private fun isUnknownRootCallInUnloadedDescription(
        element: LuaIdentifier,
        result: IdentifierClassificationResult,
    ): Boolean {
        if (result.resolutionStatus != IdentifierResolutionStatus.UNRESOLVED_FUNCTION) return false
        val api = element.project.xmakeApi
        if (api.isProjectDescriptionLoaded == true) return false
        if (LuaMemberAccessDetector.findDirectMemberAccess(element) != null) return false
        if (api.findByName(element.name).isNotEmpty()) return false
        return PsiApiLookupContext.forIdentifier(element).scopes().any { it.isDescription }
    }

    /** Takes the runtime catalog for the complete list of what xmake answers to. */
    private fun classifyWithCatalog(
        element: LuaIdentifier,
        callableInfo: CallAnalysis?
    ): IdentifierClassificationResult {
        val apiContext = PsiApiLookupContext.forIdentifier(element)

        return when {
            LuaIdentifierRoles.isFunctionDefinition(element) || LuaIdentifierRoles.isFunctionDeclarationName(element) ->
                IdentifierClassificationResult.luaHost(LuaHostIdentifierClassification.FUNCTION_DECLARATION)

            LuaIdentifierRoles.isLabel(element) || LuaIdentifierRoles.isGotoLabelReference(element) ->
                IdentifierClassificationResult.luaHost(LuaHostIdentifierClassification.LABEL)

            LuaIdentifierRoles.isLocalVariable(element) ->
                IdentifierClassificationResult.luaHost(LuaHostIdentifierClassification.LOCAL_VARIABLE)

            LuaIdentifierRoles.isParameter(element) ->
                IdentifierClassificationResult.luaHost(LuaHostIdentifierClassification.PARAMETER)

            element.isNestedCallQualifier ->
                if (isUnresolvedNestedQualifier(element, apiContext)) {
                    IdentifierClassificationResult.unresolved(IdentifierResolutionStatus.UNRESOLVED_VARIABLE)
                } else {
                    IdentifierClassificationResult.neutral()
                }

            callableInfo?.isStableFact == true ->
                IdentifierClassificationResult(
                    classificationKind = callableInfo.kind,
                    resolutionStatus = IdentifierResolutionStatus.RESOLVED
                )

            callableInfo != null ->
                IdentifierClassificationResult.neutral()

            LuaIdentifierRoles.isFunctionCall(element) &&
                    XMakeVisibleOverlaySymbolResolver.descriptionGlobalDeclaration(element, apiContext)
                        ?.let(LuaIdentifierRoles::isFunctionDeclarationName) == true ->
                IdentifierClassificationResult.luaHost(LuaHostIdentifierClassification.FUNCTION_CALL)

            LuaIdentifierRoles.isFunctionCall(element) &&
                    isUnresolvedApiCall(element, apiContext) &&
                    LuaNameVisibilityResolver.resolveLocal(element) == null ->
                IdentifierClassificationResult.unresolved(IdentifierResolutionStatus.UNRESOLVED_FUNCTION)

            LuaIdentifierRoles.isTableKey(element) ->
                IdentifierClassificationResult.luaHost(LuaHostIdentifierClassification.TABLE_KEY)

            LuaIdentifierRoles.isTableFieldAccess(element) ->
                IdentifierClassificationResult.luaHost(LuaHostIdentifierClassification.TABLE_FIELD)

            else -> classifyNonCallableSymbol(element, apiContext)
        }
    }

    private fun classifyNonCallableSymbol(
        element: LuaIdentifier,
        apiContext: ApiLookupView
    ): IdentifierClassificationResult {
        val localResolution = LuaNameVisibilityResolver.resolveLocal(element) as? LuaIdentifier
        val hasSyntheticDeclaration = XMakeVisibleOverlaySymbolResolver.hasSyntheticDeclaration(element, apiContext)
        val inferredType = IdentifierTypeInference.inferType(element, apiContext)

        return when {
            localResolution != null ->
                classifyResolvedLocal(localResolution)

            hasSyntheticDeclaration ||
                    XMakeVisibleOverlaySymbolResolver.hasDescriptionGlobal(element, apiContext) ->
                IdentifierClassificationResult.neutral()

            inferredType is XMakeType.Module || inferredType is XMakeType.Instance ->
                IdentifierClassificationResult.neutral()

            LuaIdentifierRoles.isUnresolvedVariableCandidate(element) ->
                IdentifierClassificationResult.unresolved(IdentifierResolutionStatus.UNRESOLVED_VARIABLE)

            isUnresolvedApiCall(element, apiContext) ->
                IdentifierClassificationResult.unresolved(IdentifierResolutionStatus.UNRESOLVED_FUNCTION)

            else -> IdentifierClassificationResult.neutral()
        }
    }

    private fun isUnresolvedApiCall(
        element: LuaIdentifier,
        apiContext: ApiLookupView
    ): Boolean =
        XMakeIdentifierResolver.isUnresolvedApiCall(
            element.project.xmakeApi,
            element,
            apiContext
        )

    private fun isUnresolvedNestedQualifier(
        element: LuaIdentifier,
        apiContext: ApiLookupView
    ): Boolean =
        XMakeIdentifierResolver.isUnresolvedNestedQualifier(
            element.project.xmakeApi,
            element,
            apiContext
        )

    private fun classifyResolvedLocal(resolved: LuaIdentifier): IdentifierClassificationResult {
        return when {
            LuaIdentifierRoles.isLabel(resolved) ->
                IdentifierClassificationResult.luaHost(LuaHostIdentifierClassification.LABEL)

            LuaIdentifierRoles.isParameter(resolved) -> IdentifierClassificationResult.luaHost(
                LuaHostIdentifierClassification.PARAMETER
            )

            LuaIdentifierRoles.isLocalVariable(resolved) -> IdentifierClassificationResult.luaHost(
                LuaHostIdentifierClassification.LOCAL_VARIABLE
            )

            else -> IdentifierClassificationResult.neutral()
        }
    }
}
