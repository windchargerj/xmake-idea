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
        val index = DescriptionApiRegistrationProjection(catalog)

        assertRegistration(index, "includes", DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL)
        assertRegistration(index, "print", DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION)
        assertRegistration(index, "type", DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION)
        assertRegistration(index, "is_host", DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION)
        assertRegistration(index, "add_moduledirs", DescriptionApiRegistration.PROJECT_CUSTOM)
        assertRegistration(index, "set_project", DescriptionApiRegistration.PROJECT_GENERATED)
        assertRegistration(index, "unregistered", DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL)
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
        val index = DescriptionApiRegistrationProjection(catalog)

        assertRegistration(index, "conflicted", DescriptionApiRegistration.UNKNOWN)
        assertRegistration(index, "future", DescriptionApiRegistration.UNKNOWN)
    }

    fun testProjectRegistrationWinsEvenWhenItsTypeIsAmbiguous() {
        val catalog = catalog(
            descriptionApis = listOf("override", "ambiguous"),
            registrations = listOf(
                registration("override", "function", "interpreter.builtin_modules"),
                registration("override", "keyvalues"),
                registration("ambiguous", "function", "interpreter.api_definitions"),
                registration("ambiguous", "paths"),
                registration("ambiguous", "values"),
            ),
        )
        val index = DescriptionApiRegistrationProjection(catalog)

        assertRegistration(index, "override", DescriptionApiRegistration.PROJECT_GENERATED)
        assertRegistration(index, "ambiguous", DescriptionApiRegistration.UNKNOWN)
        assertEquals("values", index.exportedType(XMakeApiName("ambiguous")))
    }

    fun testScriptBuiltinFallbackRequiresAnEntirelyMissingInterpreterRegistry() {
        fun registrationOfPrint(vararg records: XMakeRuntimeApiRegistrationFact): DescriptionApiRegistration {
            val catalog = catalog(
                descriptionApis = listOf("print"),
                scriptApis = listOf("print"),
                registrations = records.toList(),
            )
            return DescriptionApiRegistrationProjection(catalog).registrationFor(XMakeApiName("print"))
        }

        val project = registration("set_project", "values")
        val interpreter = registration("type", "function", "interpreter.builtin_modules")
        assertEquals(DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION, registrationOfPrint(project))
        assertEquals(DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL, registrationOfPrint(project, interpreter))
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
        index: DescriptionApiRegistrationProjection,
        name: String,
        expected: DescriptionApiRegistration,
    ) {
        assertEquals(
            expected,
            index.registrationFor(XMakeApiName(name)),
        )
    }
}
