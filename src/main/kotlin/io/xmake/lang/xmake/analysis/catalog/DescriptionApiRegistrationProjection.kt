package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName

private const val PROJECT_PROVIDER = "project.apis"
private val INTERPRETER_PROVIDERS = setOf("interpreter.api_definitions", "interpreter.builtin_modules")

/** Project registrations take precedence over interpreter builtins with the same name. */
internal class DescriptionApiRegistrationProjection(catalog: XMakeApiCatalog) {
    val records = catalog.runtimeApiRegistrations

    private val projectTypes = records
        .filter { it.provider == PROJECT_PROVIDER }
        .groupBy({ it.name }, { it.apiType })

    // Only dumps without any interpreter registrations need the script builtin fallback.
    private val interpreterBuiltins = records
        .filter { it.provider in INTERPRETER_PROVIDERS }
        .mapTo(mutableSetOf()) { it.name }
        .ifEmpty { catalog.scriptBuiltinApis.toSet() }

    // Explicit exports take the last nonempty type in catalog order, regardless of provider.
    private val exportedTypes = records
        .filter { it.apiType.isNotEmpty() }
        .associate { it.name to it.apiType }

    fun exportedType(name: XMakeApiName): String? = exportedTypes[name]

    fun registrationFor(name: XMakeApiName): DescriptionApiRegistration {
        val types = projectTypes[name]
        return when {
            types != null -> projectRegistration(types)
            name in interpreterBuiltins -> DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION
            else -> DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL
        }
    }

    private fun projectRegistration(types: List<String>): DescriptionApiRegistration =
        when (types.distinct().singleOrNull()) {
            "custom" -> DescriptionApiRegistration.PROJECT_CUSTOM
            "values", "paths", "keyvalues" -> DescriptionApiRegistration.PROJECT_GENERATED
            else -> DescriptionApiRegistration.UNKNOWN
        }
}
