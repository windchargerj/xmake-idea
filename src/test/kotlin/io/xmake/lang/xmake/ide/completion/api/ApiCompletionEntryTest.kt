package io.xmake.lang.xmake.ide.completion.api

import io.xmake.lang.xmake.analysis.arguments.ApiParameter
import io.xmake.lang.xmake.analysis.arguments.ApiSignatures
import io.xmake.lang.xmake.analysis.arguments.DocumentedParameter
import io.xmake.lang.xmake.analysis.arguments.DocumentedSignatures
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.script.instances.InstanceType
import junit.framework.TestCase

class ApiCompletionEntryTest : TestCase() {

    fun testEntryPreservesExactPresentationAndInsertionFacts() {
        val entry = ApiCompletionEntry(
            api = target(),
            typeText = "global",
            insertKind = ApiCompletionInsertKind.STRUCTURAL_ENTRY
        )

        assertEquals("target", entry.name)
        assertEquals("global", entry.typeText)
        assertNull(entry.kind)
        assertEquals(ApiCompletionInsertKind.STRUCTURAL_ENTRY, entry.insertKind)
    }

    fun testEntryRejectsBlankNameAndTypeText() {
        assertRejectsBlank {
            ApiCompletionEntry(
                target().copy(name = " "),
                insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES,
            )
        }
        assertRejectsBlank {
            ApiCompletionEntry(target(), " ", insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES)
        }
    }

    fun testTargetCompletionOpensAndClosesTheScope() {
        val end = target().copy(
            fullName = "target_end",
            name = "target_end",
            type = ApiType.DescriptionApi.ConfigurationDomainEnd(ConfigurationScopeKind.TARGET),
        )

        assertEquals(ApiCompletionInsertKind.STRUCTURAL_ENTRY, target().toApiCompletionEntry().insertKind)
        assertEquals(ApiCompletionInsertKind.STRUCTURAL_END, end.toApiCompletionEntry().insertKind)
    }

    fun testTargetHooksInsertCallbacksAndSettersInsertCalls() {
        fun entry(name: String) = ApiModel(
            fullName = "target.$name",
            name = name,
            type = ApiType.DescriptionApi.ConfigurationItem(ConfigurationScopeKind.TARGET),
            availability = ApiAvailability.CONFIGURATION_ONLY,
        ).toApiCompletionEntry()

        val hook = entry("on_load")
        val setter = entry("set_kind")
        assertEquals(ApiCompletionEntryKind.FUNCTION, hook.kind)
        assertEquals(ApiCompletionInsertKind.CALLBACK_BLOCK, hook.insertKind)
        assertEquals(ApiCompletionEntryKind.FUNCTION, setter.kind)
        assertEquals(ApiCompletionInsertKind.CALL_WITH_PARENTHESES, setter.insertKind)
    }

    fun testInstanceMethodsInsertCallsAndKeepMethodPresentation() {
        val method = ApiModel(
            fullName = "target:name",
            name = "name",
            type = ApiType.ScriptApi.InstanceApi(InstanceType("target")),
            availability = ApiAvailability.SCRIPT_ONLY,
        )
        val entry = method.toApiCompletionEntry(kind = ApiCompletionEntryKind.METHOD)

        assertEquals(ApiCompletionEntryKind.METHOD, entry.kind)
        assertEquals(ApiCompletionInsertKind.CALL_WITH_PARENTHESES, entry.insertKind)
    }

    private fun target() =
        ApiModel(
            fullName = "target",
            name = "target",
            type = ApiType.DescriptionApi.ConfigurationDomainEntry(ConfigurationScopeKind.TARGET),
            availability = ApiAvailability.DESCRIPTION_ONLY,
        )

    private fun assertRejectsBlank(create: () -> Unit) {
        try {
            create()
            fail("Blank completion entry fields must be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected representation invariant.
        }
    }

    fun testDocsSignaturesProvideReceiversAndEnumsForScopeApis() {
        val onLoad = DocumentedSignatures.forName("on_load")
        assertEquals(listOf("target"), onLoad?.params)
        val setKind = DocumentedSignatures.forName("set_kind")
        assertEquals(listOf("kind"), setKind?.params)
        assertEquals(
            listOf("phony", "binary", "static", "shared", "object", "headeronly", "moduleonly"),
            setKind?.enums?.getValue("kind"),
        )
        assertEquals(
            listOf(ApiParameter("policy", "string"), ApiParameter("value", "boolean")),
            ApiSignatures.parameters("set_policy", null, null),
        )
    }

    fun testCallSignatureNamesTheTypeOfEachParameter() {
        assertEquals(listOf(ApiParameter("kind", "string")), ApiSignatures.parameters("set_kind", null, null))
        assertEquals(listOf(ApiParameter("path...")), ApiSignatures.parameters("add_cleanfiles", null, "paths"))
    }

    fun testAHookIsReadFromTheEntryOfTheScopeItIsCalledIn() {
        assertEquals(
            listOf(ApiParameter("script", "function (toolchain) | string")),
            ApiSignatures.parameters("on_load", "toolchain", null),
        )
        // Rule scripts share the target signatures: no entry of their own.
        assertEquals(listOf(ApiParameter("script", "function (target)")), ApiSignatures.parameters("on_load", "rule", null))
        assertEquals(listOf(ApiParameter("script", "function (target)")), ApiSignatures.parameters("on_load", null, null))
    }

    fun testDocsSignaturesCarryTheTypeAndDescriptionOfEachParameter() {
        val setKind = DocumentedSignatures.forName("set_kind")

        assertEquals("Set target kind", setKind?.summary)
        assertEquals(
            listOf(
                DocumentedParameter(
                    name = "kind",
                    type = "string",
                    description = "Target type string, specifies the type of compilation target",
                )
            ),
            setKind?.parameters
        )
    }

    fun testScriptApiParameterIsTypedAsTheFunctionItTakes() {
        val script = DocumentedSignatures.forName("on_build_file")?.parameters?.single()

        assertEquals("script", script?.name)
        assertEquals("function (target, sourcefile, opt)", script?.type)
        assertEquals(
            DocumentedParameter(
                name = "script",
                type = "function (toolchain) | string",
                description = "Load script function with toolchain parameter, or a string referring to a sibling `.lua` file (v3.0.9 and above)",
            ),
            DocumentedSignatures.forName("toolchain.on_load")?.parameters?.single()
        )
    }

    fun testOptionsListTheKeysOfTheTrailingTable() {
        val addRequires = DocumentedSignatures.forName("add_requires")

        assertEquals(
            listOf(
                DocumentedParameter("optional", "boolean", "Set as optional package, boolean value"),
                DocumentedParameter("system", "boolean", "Disable system package detection, boolean value"),
                DocumentedParameter("verify", "boolean", "Disable package verification, boolean value"),
                DocumentedParameter("debug", "boolean", "Use debug version of package, boolean value"),
                DocumentedParameter("private", "boolean", "Use as private package, boolean value"),
                DocumentedParameter("configs", "table", "Package-specific configuration table"),
                DocumentedParameter("alias", "string", "Package alias name"),
            ),
            addRequires?.options
        )
        // One row of the docs table names all three visibility keys.
        val visibility = DocumentedSignatures.forName("set_warnings")?.options.orEmpty()
        assertEquals(listOf("public", "interface", "private"), visibility.map { it.name })
        assertEquals(1, visibility.map { it.description }.distinct().size)
        assertEquals("string|boolean|number", DocumentedSignatures.forName("get_config")?.returns)
    }

    fun testFlagsNotationNamesNoOptionKey() {
        val addFiles = DocumentedSignatures.forName("add_files")?.options.orEmpty()

        // `$flags` states that any other key is a flag, `{$flags}` a table of them.
        assertEquals(
            listOf("defines", "languages", "includedirs", "rules", "force", "sourcekind"),
            addFiles.map { it.name }
        )
        assertEquals("table", addFiles.single { it.name == "force" }.type)
    }

    fun testACallbackWithoutParametersIsAFunctionType() {
        val script = DocumentedSignatures.forName("task.on_run")?.parameters?.single()

        assertEquals(
            DocumentedParameter(name = "script", type = "function", description = "Task execution function"),
            script
        )
    }

    fun testSnapshotCarriesBaselineVersionAndComparesMajorMinorPatchNumerically() {
        assertEquals("3.1.2+HEAD.5d21e9daf", DocumentedSignatures.baselineVersion)

        assertTrue(DocumentedSignatures.isAtLeastBaseline("3.1.2"))
        assertTrue(DocumentedSignatures.isAtLeastBaseline("3.1.2+HEAD.5d21e9daf"))
        assertTrue(DocumentedSignatures.isAtLeastBaseline("3.1.2+HEAD.000000000"))
        assertTrue(DocumentedSignatures.isAtLeastBaseline("3.2.0"))
        assertTrue(DocumentedSignatures.isAtLeastBaseline("3.10.0"))
        assertTrue(DocumentedSignatures.isAtLeastBaseline("4.0.0"))

        assertFalse(DocumentedSignatures.isAtLeastBaseline("3.1.1"))
        assertFalse(DocumentedSignatures.isAtLeastBaseline("3.0.9+HEAD.2b184e178"))
        assertFalse(DocumentedSignatures.isAtLeastBaseline("2.9.9"))
        assertFalse(DocumentedSignatures.isAtLeastBaseline(null))
        assertFalse(DocumentedSignatures.isAtLeastBaseline(""))
        assertFalse(DocumentedSignatures.isAtLeastBaseline("   "))
        assertFalse(DocumentedSignatures.isAtLeastBaseline("unknown"))
        assertFalse(DocumentedSignatures.isAtLeastBaseline("3.1"))
        assertFalse(DocumentedSignatures.isAtLeastBaseline("3.1.2.0"))

        assertTrue(DocumentedSignatures.isVersionAtLeast("3.10.0", "3.2.0"))
        assertFalse(DocumentedSignatures.isVersionAtLeast("3.2.0", "3.10.0"))
        assertFalse(DocumentedSignatures.isVersionAtLeast("3.1.2", "invalid"))
    }

}
