package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName

/**
 * Projects the registration mechanism of a description global API.
 *
 * The dump names the provider of every registration: `project.apis` covers the root project
 * APIs (custom callbacks and generated value/paths/keyvalues APIs), the interpreter providers
 * cover its builtins. A name registered nowhere is an interpreter interface; the root
 * registry marks the interpreter's own root controls.
 */
internal object DescriptionApiRegistrationProjection {
    private const val PROJECT_PROVIDER = "project.apis"
    private const val INTERPRETER_PROVIDER = "interpreter.api_definitions"
    private const val INTERPRETER_BUILTIN_PROVIDER = "interpreter.builtin_modules"
    private const val CUSTOM_API_TYPE = "custom"
    private val GENERATED_API_TYPES = setOf("values", "paths", "keyvalues")

    fun project(
        name: XMakeApiName,
        catalog: XMakeApiCatalog,
    ): DescriptionApiRegistration {
        val registrations = catalog.runtimeApiRegistrations.filter { it.name == name }
        val projectApiTypes = registrations
            .filter { it.provider == PROJECT_PROVIDER }
            .map { it.apiType }
            .distinct()
        if (projectApiTypes.isNotEmpty()) {
            return if (projectApiTypes.size == 1) {
                when (projectApiTypes.single()) {
                    CUSTOM_API_TYPE -> DescriptionApiRegistration.PROJECT_CUSTOM
                    in GENERATED_API_TYPES -> DescriptionApiRegistration.PROJECT_GENERATED
                    else -> DescriptionApiRegistration.UNKNOWN
                }
            } else {
                DescriptionApiRegistration.UNKNOWN
            }
        }
        if (registrations.any { it.provider == INTERPRETER_BUILTIN_PROVIDER || it.provider == INTERPRETER_PROVIDER }) {
            return DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION
        }
        val hasProviderRegistrations = catalog.runtimeApiRegistrations.any { registration ->
            registration.provider == INTERPRETER_BUILTIN_PROVIDER || registration.provider == INTERPRETER_PROVIDER
        }
        // An older dump names no interpreter provider; its script builtin list identifies
        // the shared interpreter functions it exports, and the rest are root controls.
        if (!hasProviderRegistrations && catalog.scriptBuiltinApis.any { it == name }) {
            return DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION
        }
        return DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL
    }
}
