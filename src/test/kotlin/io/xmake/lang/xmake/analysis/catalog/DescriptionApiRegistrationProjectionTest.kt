package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiRegistrationFact
import junit.framework.TestCase

class DescriptionApiRegistrationProjectionTest : TestCase() {

    fun testRegistrationKindFollowsRuntimeProviderAndInterpreterComposition() {
        val catalog = catalog(
            descriptionApis = listOf(
                "includes",
                "print",
                "type",
                "is_host",
                "add_moduledirs",
                "set_project",
                "unregistered",
            ),
            scriptApis = listOf("print", "is_host", "is_plat"),
            rootApis = listOf("includes"),
            registrations = listOf(
                registration("print", "function", "interpreter.builtin_modules"),
                registration("type", "function", "interpreter.builtin_modules"),
                registration("is_host", "custom", "interpreter.api_definitions"),
                registration("add_moduledirs", "custom"),
                registration("set_project", "values"),
            ),
        )

        assertRegistration(catalog, "includes", DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL)
        assertRegistration(catalog, "print", DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION)
        assertRegistration(catalog, "type", DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION)
        assertRegistration(catalog, "is_host", DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION)
        assertRegistration(catalog, "add_moduledirs", DescriptionApiRegistration.PROJECT_CUSTOM)
        assertRegistration(catalog, "set_project", DescriptionApiRegistration.PROJECT_GENERATED)
        assertRegistration(catalog, "unregistered", DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL)
    }

    fun testConflictingOrUnknownProviderTypesStayUnknown() {
        val catalog = catalog(
            descriptionApis = listOf("conflicted", "future"),
            registrations = listOf(
                registration("conflicted", "values"),
                registration("conflicted", "custom"),
                registration("future", "future-type"),
            ),
        )

        assertRegistration(catalog, "conflicted", DescriptionApiRegistration.UNKNOWN)
        assertRegistration(catalog, "future", DescriptionApiRegistration.UNKNOWN)
    }

    private fun catalog(
        descriptionApis: List<String>,
        scriptApis: List<String> = emptyList(),
        rootApis: List<String> = emptyList(),
        registrations: List<XMakeRuntimeApiRegistrationFact> = emptyList(),
    ): XMakeApiCatalog = XMakeApiCatalog.from(
        XMakeRuntimeApiFacts(
            descriptionBuiltinApis = descriptionApis.map(::XMakeApiName),
            scriptBuiltinApis = scriptApis.map(::XMakeApiName),
            runtimeApiRegistrations = registrations,
            rootApiRegistrations = rootApis,
        ),
    )

    private fun registration(
        name: String,
        apiType: String,
        provider: String = "project.apis",
    ): XMakeRuntimeApiRegistrationFact = XMakeRuntimeApiRegistrationFact(
        name = XMakeApiName(name),
        provider = provider,
        apiType = apiType,
    )

    private fun assertRegistration(
        catalog: XMakeApiCatalog,
        name: String,
        expected: DescriptionApiRegistration,
    ) {
        assertEquals(
            expected,
            DescriptionApiRegistrationProjection.project(XMakeApiName(name), catalog),
        )
    }
}
