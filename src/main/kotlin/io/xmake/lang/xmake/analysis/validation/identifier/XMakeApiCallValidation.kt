package io.xmake.lang.xmake.analysis.validation.identifier

import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.analysis.validation.IdentifierValidationIssue
import io.xmake.lang.lua.analysis.validation.IdentifierValidationSeverity
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.classification.call.CallClassification
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.context.ScopeTable
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability.Availability
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.identifier.isUnqualifiedApi
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.luaEnvironment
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
        call: CallClassification?
    ): IdentifierValidationIssue? {
        if (call?.isFromStablePsi == true && call.kind in callsOutsidePlainApiLookup) return null
        if (element.containingFile?.let(::shouldSkipDescriptionChecks) == true) return null

        val context = LookupContext.forIdentifier(element)
        if (LuaIdentifierRoles.isMemberName(element) || hasNonApiBinding(element, context)) return null

        return scopeStructureIssue(element) ?: apiAvailabilityIssue(element, context)
    }

    // An overlay FUNCTION_CALL may still name a restricted API.
    private val callsOutsidePlainApiLookup = setOf<IdentifierClassificationKind>(
        LuaHostIdentifierClassification.FUNCTION_CALL,
        XMakeOverlayIdentifierClassification.MODULE_CALL,
        XMakeOverlayIdentifierClassification.INSTANCE_METHOD
    )

    private fun hasNonApiBinding(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
    ): Boolean =
        LuaNameVisibility.resolveBinding(
            element,
            environment = apiContext.luaEnvironment,
        ) != null ||
            XMakeVisibleOverlaySymbolResolver.hasSyntheticDeclaration(element, apiContext) ||
            element.project.xmakeApi.isBuiltinModule(element.name, apiContext)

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
        val api = element.project.xmakeApi
        val apiModels = api.findByName(name).filter { it.isUnqualifiedApi }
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
        if (file != null && api.isImportedReceiver(file, name, element)) return null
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
}
