package io.xmake.lang.xmake.analysis.arguments

import io.xmake.project.language.XMakeApiValueCheck
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.toApiCatalog
import junit.framework.TestCase

class RuntimeArgumentsTest : TestCase() {

    fun testKnownScopeUsesItsOwnKindsAndUnknownScopeCombinesThem() {
        val apis = XMakeApis(
            apiValueChecks = listOf(
                XMakeApiValueCheck("target", "kind", listOf("binary", "static")),
                XMakeApiValueCheck("package", "kind", listOf("binary", "library")),
            ),
        )
        val runtime = RuntimeArguments(apis.toApiCatalog())

        assertEquals(setOf("binary", "static"), runtime.valuesFor("target", "kind")?.toSet())
        assertEquals(setOf("binary", "library"), runtime.valuesFor("package", "kind")?.toSet())
        val combined = requireNotNull(runtime.valuesFor(null, "kind"))
        assertEquals(listOf("binary", "library", "static"), combined.sorted())
    }

    fun testOnlyCompatibleDocumentationFillsMissingChecks() {
        val installed = XMakeApis(xmakeVersion = DocumentedSignatures.baselineVersion)
        val runtime = RuntimeArguments(installed.toApiCatalog())
        val kinds = ArgumentRoles.resolve("set_kind", 0, "target", "values", runtime)
        assertTrue(requireNotNull(kinds?.choices).values.containsAll(listOf("binary", "static", "shared")))

        for (version in listOf(null, "3.1.1")) {
            val older = RuntimeArguments(installed.copy(xmakeVersion = version).toApiCatalog())
            assertNull(ArgumentRoles.resolve("set_kind", 0, "target", "values", older))
            assertNull(ArgumentRoles.resolve("set_runtimes", 0, "target", "values", older))
            assertEquals(
                ArgumentRole.FUNCTION_VALUE,
                ArgumentRoles.resolve("on_load", 0, "target", "script", older)?.role,
            )
        }
    }

    fun testRuntimeChecksAndToolchainsSupplyValuesRegardlessOfDocumentationVersion() {
        for (version in listOf("3.0.9", DocumentedSignatures.baselineVersion)) {
            val apis = XMakeApis(
                xmakeVersion = version,
                apiValueChecks = listOf(XMakeApiValueCheck("target", "kind", listOf("binary", "static"))),
                runtimes = listOf("MT", "MD"),
            )
            val runtime = RuntimeArguments(apis.toApiCatalog())
            val kinds = ArgumentRoles.resolve("set_kind", 0, "target", "values", runtime)
            val runtimes = ArgumentRoles.resolve("set_runtimes", 0, "target", "values", runtime)
            assertEquals("kind on $version", setOf("binary", "static"), kinds?.choices?.values?.toSet())
            assertEquals("runtimes on $version", setOf("MT", "MD"), runtimes?.choices?.values?.toSet())
        }
    }

    fun testToolsetDistinguishesTheDocumentedToolKindFromTheToolName() {
        val apis = XMakeApis(xmakeVersion = DocumentedSignatures.baselineVersion)
        val runtime = RuntimeArguments(apis.toApiCatalog())
        val kind = ArgumentRoles.resolve("set_toolset", 0, "target", "keyvalues", runtime)
        val tool = ArgumentRoles.resolve("set_toolset", 1, "target", "keyvalues", runtime)

        assertEquals("toolname", kind?.choices?.parameter)
        assertTrue("cc" in requireNotNull(kind?.choices).values)
        assertEquals(ArgumentRole.TOOL_NAME, tool?.role)
    }

    fun testRegisteredWarningsKeepTheirRoleWhenNoChoicesAreAvailable() {
        val warnings = ArgumentRoles.resolve("set_warnings", 1, "target", "values", null)
        assertEquals(ArgumentRole.ENUM_VALUES, warnings?.role)
        assertNull(warnings?.choices)
    }

    fun testEmptyCheckerTakesPrecedenceOverToolchainsAndDocumentation() {
        val apis = XMakeApis(
            xmakeVersion = DocumentedSignatures.baselineVersion,
            runtimes = listOf("MT", "MD"),
            apiValueChecks = listOf(XMakeApiValueCheck("target", "runtimes")),
        )
        val runtime = RuntimeArguments(apis.toApiCatalog())
        val result = ArgumentRoles.resolve("set_runtimes", 0, "target", "values", runtime)

        assertEquals(emptyList<String>(), result?.choices?.values)
    }
}
