package io.xmake.lang.xmake.analysis.validation.identifier

import io.xmake.lang.lua.analysis.validation.IdentifierValidationIssue
import io.xmake.lang.lua.analysis.validation.IdentifierValidationSeverity
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.imports.importsAt
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability.Availability
import io.xmake.lang.xmake.analysis.names.isUnqualifiedApi
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.ScopeTable
import io.xmake.lang.xmake.analysis.scopes.domainState
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.description.scope.ScopeTableKeys
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeApiCallValidation {

    fun validate(element: LuaIdentifier, context: ApiLookupView): IdentifierValidationIssue? {
        if (element.containingFile?.let(::shouldSkipDescriptionChecks) == true) return null
        return scopeStructureIssue(element) ?: apiAvailabilityIssue(element, context)
    }

    private fun scopeStructureIssue(element: LuaIdentifier): IdentifierValidationIssue? {
        val issue = element.domainState().issues
            .firstOrNull { it.severity == DescriptionScopeIssue.Severity.ERROR } ?: return null
        return IdentifierValidationIssue(
            message = issue.message,
            availableScopes = emptyList(),
            severity = IdentifierValidationSeverity.ERROR,
            errorElement = element
        )
    }

    private fun apiAvailabilityIssue(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
    ): IdentifierValidationIssue? {
        val name = element.name
        val apiModels = element.project.xmakeAnalysis.catalog.findByName(name).filter { it.isUnqualifiedApi }
        val availableModels = apiModels.filter { ApiContextualAvailability.isAvailable(it, apiContext) }
        if (availableModels.isNotEmpty()) {
            if (availableModels.none { it.isDeprecatedRootApi }) return null
            return IdentifierValidationIssue(
                message = "API '$name' is deprecated, please use includes() instead",
                availableScopes = emptyList(),
                severity = IdentifierValidationSeverity.WARNING,
                errorElement = element
            )
        }

        if (apiModels.isEmpty()) return null
        // Script lookup already considered receiver bindings. Other callers can share an imported name.
        val file = element.containingFile as? XMakeFile
        if (!apiContext.hasScriptScope && file?.importsAt(element)?.resolveReceiver(name) != null) return null
        if (apiModels.any { ApiContextualAvailability.availabilityOf(it, apiContext) == Availability.UNKNOWN }) return null

        // A global with unknown registration may still be available through the interpreter.
        val hasUnknownGlobal = apiModels.any { model ->
            model.type is ApiType.DescriptionApi.GlobalInterface &&
                model.registration == DescriptionApiRegistration.UNKNOWN
        }
        if (hasUnknownGlobal) return null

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

    /** Each scope table key must map to an API available in that scope. */
    fun validateScopeTableKey(key: LuaIdentifier): IdentifierValidationIssue? {
        val scopeTable = ScopeTable.keyAt(key) ?: return null
        if (key.containingFile?.let(::shouldSkipDescriptionChecks) == true) return null
        val apiNames = key.project.xmakeAnalysis.catalog
            .availableTopLevelCallables(ApiLookupView.configuration(scopeTable.scopeKind))
            .map { it.name }
            .toSet()
        if (apiNames.isEmpty() || ScopeTableKeys.apiForTableKey(key.name, apiNames) != null) return null

        return IdentifierValidationIssue(
            message = "unknown ${key.name} for ${scopeTable.scopeKind.toDescriptionKeyword()}(\"${scopeTable.name}\")",
            availableScopes = emptyList(),
            severity = IdentifierValidationSeverity.ERROR,
            errorElement = key
        )
    }
}
