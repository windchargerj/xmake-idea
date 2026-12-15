package io.xmake.lang.xmake.ide.completion.api

import io.xmake.lang.xmake.analysis.arguments.XMakeApiParameter
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsParameter
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsSignatures
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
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

    fun testEnumOrderRemainsStable() {
        assertEquals(
            listOf(ApiCompletionEntryKind.FUNCTION, ApiCompletionEntryKind.METHOD),
            ApiCompletionEntryKind.entries
        )
        assertEquals(
            listOf(
                ApiCompletionInsertKind.STRUCTURAL_ENTRY,
                ApiCompletionInsertKind.STRUCTURAL_END,
                ApiCompletionInsertKind.CALL_WITH_PARENTHESES,
                // Appended last so existing ordinals stay stable for consumers.
                ApiCompletionInsertKind.CALLBACK_BLOCK
            ),
            ApiCompletionInsertKind.entries
        )
    }

    private fun target() =
        ApiModel(
                fullName = "target",
                name = "target",
                type = ApiType.DescriptionApi.ConfigurationDomainEntry(ConfigurationDomainType.TARGET),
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
        val onLoad = XMakeDocsSignatures.forName("on_load")
        assertEquals(listOf("target"), onLoad?.params)
        val setKind = XMakeDocsSignatures.forName("set_kind")
        assertEquals(listOf("kind"), setKind?.params)
        assertEquals(
            listOf("phony", "binary", "static", "shared", "object", "headeronly", "moduleonly"),
            setKind?.enums?.getValue("kind"),
        )
        assertEquals(
            listOf(XMakeApiParameter("policy", "string"), XMakeApiParameter("value", "boolean")),
            XMakeApiSignatures.parameters("set_policy", null, null),
        )
    }

    fun testCallSignatureNamesTheTypeOfEachParameter() {
        assertEquals(listOf(XMakeApiParameter("kind", "string")), XMakeApiSignatures.parameters("set_kind", null, null))
        assertEquals(listOf(XMakeApiParameter("path...")), XMakeApiSignatures.parameters("add_cleanfiles", null, "paths"))
    }

    fun testAHookIsReadFromTheEntryOfTheScopeItIsCalledIn() {
        assertEquals(
            listOf(XMakeApiParameter("script", "function (toolchain) | string")),
            XMakeApiSignatures.parameters("on_load", "toolchain", null),
        )
        // Rule scripts share the target signatures: no entry of their own.
        assertEquals(listOf(XMakeApiParameter("script", "function (target)")), XMakeApiSignatures.parameters("on_load", "rule", null))
        assertEquals(listOf(XMakeApiParameter("script", "function (target)")), XMakeApiSignatures.parameters("on_load", null, null))
    }

    fun testDocsSignaturesCarryTheTypeAndDescriptionOfEachParameter() {
        val setKind = XMakeDocsSignatures.forName("set_kind")

        assertEquals("Set target kind", setKind?.summary)
        assertEquals(
            listOf(
                XMakeDocsParameter(
                    name = "kind",
                    type = "string",
                    description = "Target type string, specifies the type of compilation target",
                )
            ),
            setKind?.parameters
        )
    }

    fun testScriptApiParameterIsTypedAsTheFunctionItTakes() {
        val script = XMakeDocsSignatures.forName("on_build_file")?.parameters?.single()

        assertEquals("script", script?.name)
        assertEquals("function (target, sourcefile, opt)", script?.type)
        assertEquals(
            XMakeDocsParameter(
                name = "script",
                type = "function (toolchain) | string",
                description = "Load script function with toolchain parameter, or a string referring to a sibling `.lua` file (v3.0.9 and above)",
            ),
            XMakeDocsSignatures.forName("toolchain.on_load")?.parameters?.single()
        )
    }

    fun testOptionsListTheKeysOfTheTrailingTable() {
        val addRequires = XMakeDocsSignatures.forName("add_requires")

        assertEquals(
            listOf(
                XMakeDocsParameter("optional", "boolean", "Set as optional package, boolean value"),
                XMakeDocsParameter("system", "boolean", "Disable system package detection, boolean value"),
                XMakeDocsParameter("verify", "boolean", "Disable package verification, boolean value"),
                XMakeDocsParameter("debug", "boolean", "Use debug version of package, boolean value"),
                XMakeDocsParameter("private", "boolean", "Use as private package, boolean value"),
                XMakeDocsParameter("configs", "table", "Package-specific configuration table"),
                XMakeDocsParameter("alias", "string", "Package alias name"),
            ),
            addRequires?.options
        )
        // One row of the docs table names all three visibility keys.
        val visibility = XMakeDocsSignatures.forName("set_warnings")?.options.orEmpty()
        assertEquals(listOf("public", "interface", "private"), visibility.map { it.name })
        assertEquals(1, visibility.map { it.description }.distinct().size)
        assertEquals("string|boolean|number", XMakeDocsSignatures.forName("get_config")?.returns)
    }

    fun testFlagsNotationNamesNoOptionKey() {
        val addFiles = XMakeDocsSignatures.forName("add_files")?.options.orEmpty()

        // `$flags` states that any other key is a flag, `{$flags}` a table of them.
        assertEquals(
            listOf("defines", "languages", "includedirs", "rules", "force", "sourcekind"),
            addFiles.map { it.name }
        )
        assertEquals("table", addFiles.single { it.name == "force" }.type)
    }

    fun testACallbackWithoutParametersIsAFunctionType() {
        val script = XMakeDocsSignatures.forName("task.on_run")?.parameters?.single()

        assertEquals(
            XMakeDocsParameter(name = "script", type = "function", description = "Task execution function"),
            script
        )
    }

    fun testSnapshotCarriesBaselineVersionAndComparesMajorMinorPatchNumerically() {
        assertEquals("3.1.2+HEAD.5d21e9daf", XMakeDocsSignatures.baselineVersion)

        assertTrue(XMakeDocsSignatures.isAtLeastBaseline("3.1.2"))
        assertTrue(XMakeDocsSignatures.isAtLeastBaseline("3.1.2+HEAD.5d21e9daf"))
        assertTrue(XMakeDocsSignatures.isAtLeastBaseline("3.1.2+HEAD.000000000"))
        assertTrue(XMakeDocsSignatures.isAtLeastBaseline("3.2.0"))
        assertTrue(XMakeDocsSignatures.isAtLeastBaseline("3.10.0"))
        assertTrue(XMakeDocsSignatures.isAtLeastBaseline("4.0.0"))

        assertFalse(XMakeDocsSignatures.isAtLeastBaseline("3.1.1"))
        assertFalse(XMakeDocsSignatures.isAtLeastBaseline("3.0.9+HEAD.2b184e178"))
        assertFalse(XMakeDocsSignatures.isAtLeastBaseline("2.9.9"))
        assertFalse(XMakeDocsSignatures.isAtLeastBaseline(null))
        assertFalse(XMakeDocsSignatures.isAtLeastBaseline(""))
        assertFalse(XMakeDocsSignatures.isAtLeastBaseline("   "))
        assertFalse(XMakeDocsSignatures.isAtLeastBaseline("unknown"))
        assertFalse(XMakeDocsSignatures.isAtLeastBaseline("3.1"))
        assertFalse(XMakeDocsSignatures.isAtLeastBaseline("3.1.2.0"))

        assertTrue(XMakeDocsSignatures.isVersionAtLeast("3.10.0", "3.2.0"))
        assertFalse(XMakeDocsSignatures.isVersionAtLeast("3.2.0", "3.10.0"))
        assertFalse(XMakeDocsSignatures.isVersionAtLeast("3.1.2", "invalid"))
    }

}
