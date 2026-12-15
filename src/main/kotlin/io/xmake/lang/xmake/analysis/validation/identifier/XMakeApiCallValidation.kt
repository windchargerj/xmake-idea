package io.xmake.lang.xmake.analysis.validation.identifier

import io.xmake.lang.lua.analysis.LuaNameVisibilityResolver
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.analysis.validation.IdentifierValidationIssue
import io.xmake.lang.lua.analysis.validation.IdentifierValidationSeverity
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysis
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysisSource
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.context.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.analysis.context.ScopeTable
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.description.scope.ScopeTableKeys
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeApiCallValidation {

    fun validate(
        element: LuaIdentifier,
        callableInfo: CallAnalysis?
    ): IdentifierValidationIssue? {
        if (bypassesApiAvailabilityValidation(callableInfo)) {
            return null
        }
        // Nothing in a file the IDE cannot judge as a description is judged.
        if (element.containingFile?.let(UnjudgedDescriptionFiles::holds) == true) {
            return null
        }

        val apiContext = PsiApiLookupContext.forIdentifier(element)
        // A name that means something else where it stands is no API call: a local, a name an
        // import bound, a global a description file declared, or a builtin module, the `os` of
        // `os.projectdir()` inside a scope, whatever script API shares the name.
        if (namesSomethingElseThere(element, apiContext)) {
            return null
        }

        if (LuaMemberAccessDetector.findDirectMemberAccess(element) != null) {
            return null
        }

        return scopeStructureIssue(element) ?: unavailableApiIssue(element, apiContext)
    }

    private fun namesSomethingElseThere(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
    ): Boolean =
        LuaNameVisibilityResolver.resolveLocal(element) != null ||
            XMakeVisibleOverlaySymbolResolver.hasSyntheticDeclaration(element, apiContext) ||
            XMakeVisibleOverlaySymbolResolver.hasDescriptionGlobal(element, apiContext) ||
            element.project.xmakeApi.isBuiltinModule(element.name, apiContext)

    /** Description-scope issue detection requires structural accuracy, not heuristic tolerance. */
    private fun scopeStructureIssue(element: LuaIdentifier): IdentifierValidationIssue? =
        PsiDomainContextQuery.stateAt(element).issues
            .firstOrNull { it.severity == DescriptionScopeIssue.Severity.ERROR }
            ?.let { issue ->
                IdentifierValidationIssue(
                    message = issue.message,
                    availableScopes = emptyList(),
                    severity = IdentifierValidationSeverity.ERROR,
                    errorElement = element
                )
            }

    /** The API the plain call names, judged where it stands. xmake still runs a deprecated
     *  alias and warns, so an answered call reports the deprecation instead of staying silent. */
    private fun unavailableApiIssue(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
    ): IdentifierValidationIssue? {
        val name = element.name
        val api = element.project.xmakeApi
        val apiModels = api.findByName(name)
        val availableModels = apiModels.filter { ApiContextualAvailability.isAvailable(it, apiContext) }
        if (availableModels.isNotEmpty()) {
            if (availableModels.none { it.isDeprecatedRootApi }) {
                return null
            }
            return IdentifierValidationIssue(
                message = "API '${element.name}' is deprecated, please use includes() instead",
                availableScopes = emptyList(),
                severity = IdentifierValidationSeverity.WARNING,
                errorElement = element
            )
        }

        val file = element.containingFile as? XMakeFile
        if (file != null && api.isImportedReceiver(file, name, element)) {
            return null
        }

        if (apiModels.any { api ->
                api.type is ApiType.DescriptionApi.GlobalInterface &&
                    api.registration == DescriptionApiRegistration.UNKNOWN
            }
        ) {
            return null
        }

        if (apiModels.isEmpty()) return null
        val availableScopes = ApiContextualAvailability.describeAvailabilities(apiModels)
            .ifEmpty { listOf("none") }
        val message =
            "API '$name' is not available in ${ApiContextualAvailability.describeContext(apiContext)}. " +
                "Available in: ${availableScopes.joinToString(", ")}"
        return IdentifierValidationIssue(
            message = message,
            availableScopes = availableScopes,
            severity = IdentifierValidationSeverity.ERROR,
            errorElement = element
        )
    }

    /** A key of a scope given as a table stands for one API of the scope; xmake stops on a key
     *  no API answers to, with the message given here. */
    fun validateScopeTableKey(key: LuaIdentifier): IdentifierValidationIssue? {
        val scopeTable = ScopeTable.keyAt(key) ?: return null
        if (key.containingFile?.let(UnjudgedDescriptionFiles::holds) == true) return null
        val apiNames = key.project.xmakeApi
            .availableTopLevelCallables(ApiLookupView.configuration(scopeTable.type))
            .map { it.name }
            .toSet()
        if (apiNames.isEmpty() || ScopeTableKeys.apiForTableKey(key.name, apiNames) != null) return null

        return IdentifierValidationIssue(
            message = "unknown ${key.name} for ${scopeTable.type.toDescriptionKeyword()}(\"${scopeTable.name}\")",
            availableScopes = emptyList(),
            severity = IdentifierValidationSeverity.ERROR,
            errorElement = key
        )
    }

    private fun bypassesApiAvailabilityValidation(callableInfo: CallAnalysis?): Boolean {
        return callableInfo?.source == CallAnalysisSource.STABLE_PSI &&
            callableInfo.kind in setOf(
                LuaHostIdentifierClassification.FUNCTION_CALL,
                XMakeOverlayIdentifierClassification.MODULE_CALL,
                XMakeOverlayIdentifierClassification.INSTANCE_METHOD
            )
    }
}
