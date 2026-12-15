package io.xmake.lang.xmake.ide.completion.api


import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.catalog.testProjectApiIndex
import io.xmake.project.language.XMakeApis

class XMakeApiCompletionAdapterTest : XMakeTestCase() {

    fun testTopLevelApiCompletionEntryPreservesPresentationAndInsertionSemantics() {
        assertCompletionEntry(
            entry = apiByFullName("set_project").toApiCompletionEntry(),
            name = "set_project",
            typeText = "global",
            kind = ApiCompletionEntryKind.FUNCTION,
            insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES
        )
    }

    fun testStructuralCompletionEntriesPreserveInsertionSemantics() {
        assertCompletionEntry(
            entry = apiByFullName("target").toApiCompletionEntry(),
            name = "target",
            typeText = "target",
            kind = ApiCompletionEntryKind.FUNCTION,
            insertKind = ApiCompletionInsertKind.STRUCTURAL_ENTRY
        )

        assertCompletionEntry(
            entry = apiByFullName("target_end").toApiCompletionEntry(),
            name = "target_end",
            typeText = "target_end",
            kind = ApiCompletionEntryKind.FUNCTION,
            insertKind = ApiCompletionInsertKind.STRUCTURAL_END
        )
    }

    /** A scope the project's xmake registers, such as `xpack`, completes the way the built-in
     *  ones do. */
    fun testAScopeRegisteredAtRuntimeCompletesLikeTheBuiltInOnes() {
        publishXMakeApis(XMakeApis(projectScopeKinds = listOf("option", "package", "rule", "target", "task", "toolchain", "xpack")))

        assertCompletionEntry(
            entry = apiByFullName("xpack").toApiCompletionEntry(),
            name = "xpack",
            typeText = "xpack",
            kind = ApiCompletionEntryKind.FUNCTION,
            insertKind = ApiCompletionInsertKind.STRUCTURAL_ENTRY
        )
        assertCompletionEntry(
            entry = apiByFullName("xpack_end").toApiCompletionEntry(),
            name = "xpack_end",
            typeText = "xpack_end",
            kind = ApiCompletionEntryKind.FUNCTION,
            insertKind = ApiCompletionInsertKind.STRUCTURAL_END
        )
    }

    fun testModuleFunctionCompletionEntryPreservesTypeTextOverride() {
        assertCompletionEntry(
            entry = apiByFullName("core.base.json.encode").toApiCompletionEntry(typeText = "core.base.json"),
            name = "encode",
            typeText = "core.base.json",
            kind = ApiCompletionEntryKind.FUNCTION,
            insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES
        )
    }

    fun testInstanceMethodCompletionEntryPreservesTypeTextAndKindOverride() {
        assertCompletionEntry(
            entry = apiByFullName("target:name").toApiCompletionEntry(
                typeText = "target",
                kind = ApiCompletionEntryKind.METHOD
            ),
            name = "name",
            typeText = "target",
            kind = ApiCompletionEntryKind.METHOD,
            insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES
        )
    }

    fun testDocumentedParameterNamesWinOverTheRuntimeType() {
        publishRuntimeApiTypes("target.set_kind" to "values")

        assertEquals("(kind: string)", apiByFullName("target.set_kind").toApiCompletionEntry().signature)
    }

    fun testUndocumentedApiGetsTheSignatureOfItsRuntimeType() {
        publishRuntimeApiTypes(
            "target.add_cleanfiles" to "paths",
            "target.after_load" to "script",
        )

        assertEquals("(path...)", apiByFullName("target.add_cleanfiles").toApiCompletionEntry().signature)
        assertEquals("(script)", apiByFullName("target.after_load").toApiCompletionEntry().signature)
    }

    fun testAHookShowsTheSignatureTheDocsGiveItsOwnScope() {
        assertEquals(
            "(script: function (toolchain) | string)",
            apiByFullName("toolchain.on_load").toApiCompletionEntry().signature,
        )
        // Rule scripts share the target signatures: no entry of their own.
        assertEquals("(script: function (target))", apiByFullName("rule.on_load").toApiCompletionEntry().signature)
    }

    fun testApiWithoutDocsOrRuntimeTypeHasNoSignature() {
        assertNull(apiByFullName("target.add_cleanfiles").toApiCompletionEntry().signature)
    }

    private fun apiByFullName(fullName: String) =
        requireNotNull(project.testProjectApiIndex().findByFullName(fullName)) { "Missing test API: $fullName" }

    private fun assertCompletionEntry(
        entry: ApiCompletionEntry,
        name: String,
        typeText: String,
        kind: ApiCompletionEntryKind,
        insertKind: ApiCompletionInsertKind
    ) {
        assertEquals(name, entry.name)
        assertEquals(typeText, entry.typeText)
        assertEquals(kind, entry.kind)
        assertEquals(insertKind, entry.insertKind)
    }
}
