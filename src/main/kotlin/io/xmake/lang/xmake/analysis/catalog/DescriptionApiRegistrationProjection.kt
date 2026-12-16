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

    private val interpreterProviders = setOf(INTERPRETER_PROVIDER, INTERPRETER_BUILTIN_PROVIDER)

    /** A dump can report several providers for one name. Keep their roles separate. */
    class Index(catalog: XMakeApiCatalog) {
        val records = catalog.runtimeApiRegistrations
        private val projectTypes = records
            .filter { it.provider == PROJECT_PROVIDER }
            .groupBy({ it.name }, { it.apiType })

        // Only dumps with no interpreter records at all need the old script-builtin fallback.
        private val interpreterBuiltins = records
            .filter { it.provider in interpreterProviders }
            .mapTo(mutableSetOf()) { it.name }
            .ifEmpty { catalog.scriptBuiltinApis.toSet() }

        // Explicit exports take the last nonempty type, regardless of provider.
        private val exportedTypes = records
            .filter { it.apiType.isNotEmpty() }
            .associate { it.name to it.apiType }

        fun exportedType(name: XMakeApiName): String? = exportedTypes[name]

        fun registrationFor(name: XMakeApiName): DescriptionApiRegistration {
            val types = projectTypes[name]
            if (types != null) {
                return when (types.distinct().singleOrNull()) {
                    CUSTOM_API_TYPE -> DescriptionApiRegistration.PROJECT_CUSTOM
                    in GENERATED_API_TYPES -> DescriptionApiRegistration.PROJECT_GENERATED
                    else -> DescriptionApiRegistration.UNKNOWN
                }
            }
            return if (name in interpreterBuiltins) DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION
            else DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL
        }
    }
}
