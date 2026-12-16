package io.xmake.lang.xmake.analysis.validation.identifier

import io.xmake.lang.lua.analysis.validation.IdentifierValidationIssue
import io.xmake.lang.lua.analysis.validation.IdentifierValidationSeverity
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability.Availability
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.names.classification.CallClassification
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.LuaIdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind
import io.xmake.lang.xmake.analysis.names.isUnqualifiedApi
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.LookupContext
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

    fun validate(
        element: LuaIdentifier,
        call: CallClassification?
    ): IdentifierValidationIssue? {
        if (call?.isFromStablePsi == true && call.kind in callsOutsidePlainApiLookup) return null
        if (element.containingFile?.let(::shouldSkipDescriptionChecks) == true) return null

        val context = LookupContext.forIdentifier(element)
        if (LuaIdentifierRoles.isMemberName(element) || hasNonApiBinding(element, context)) return null

        return scopeStructureIssue(element) ?: apiAvailabilityIssue(element, context)
    }

    // An overlay FUNCTION_CALL may still name a restricted API.
    private val callsOutsidePlainApiLookup = setOf<IdentifierKind>(
        LuaIdentifierKind.FUNCTION_CALL,
        XMakeCallKind.MODULE_CALL,
        XMakeCallKind.INSTANCE_METHOD
    )

    private fun hasNonApiBinding(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
    ): Boolean =
        when (VisibleSymbolResolver.resolve(element, apiContext)) {
            null, is VisibleSymbol.BuiltinApi -> false
            else -> true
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
        val api = element.project.xmakeAnalysis
        val apiModels = api.catalog.findByName(name).filter { it.isUnqualifiedApi }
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

        val file = element.containingFile as? XMakeFile
        if (file != null && api.imports.isImportedReceiver(file, name, element)) return null
        if (apiModels.isEmpty()) return null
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
