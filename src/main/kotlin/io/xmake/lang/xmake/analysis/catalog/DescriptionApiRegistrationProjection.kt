package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName

/** Project registrations take precedence over interpreter builtins with the same name. */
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
        val allRegistrations = catalog.runtimeApiRegistrations
        val registrations = allRegistrations.filter { it.name == name }
        val projectApiTypes = registrations
            .filter { it.provider == PROJECT_PROVIDER }
            .map { it.apiType }
            .distinct()
        if (projectApiTypes.isNotEmpty()) {
            val type = projectApiTypes.singleOrNull() ?: return DescriptionApiRegistration.UNKNOWN
            return when (type) {
                CUSTOM_API_TYPE -> DescriptionApiRegistration.PROJECT_CUSTOM
                in GENERATED_API_TYPES -> DescriptionApiRegistration.PROJECT_GENERATED
                else -> DescriptionApiRegistration.UNKNOWN
            }
        }

        // Older dumps identify shared interpreter functions only in the script builtin list.
        val isBuiltin = if (allRegistrations.any { it.provider in interpreterProviders }) {
            registrations.any { it.provider in interpreterProviders }
        } else {
            name in catalog.scriptBuiltinApis
        }
        return if (isBuiltin) DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION
        else DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL
    }

    private val interpreterProviders = setOf(INTERPRETER_PROVIDER, INTERPRETER_BUILTIN_PROVIDER)
}
