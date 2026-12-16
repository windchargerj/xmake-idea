package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase

class ImportReceiverShadowingTest : XMakeTestCase() {

    fun testUnresolvedImportLeavesTheEarlierReceiverVisible() {
        code {
            targetHook(
                body = """
                    probe()
                    import("core.base.json", {alias = "shared"})
                    import("missing.unknown", {alias = "shared"})
                    shared.encode({})
                """
            )
        }.editor {
            importsAt(identifiers("probe").single()).visibleName("shared").isNotVisible()
            importsAt(identifiers("shared").single()).visibleName("shared").fromImport("core.base.json")
        }
    }

    fun testCaptureDoesNotReplaceTheReceiverWithTheSameName() {
        code {
            targetHook(
                body = """
                    import("core.base.json")
                    local json = import("core.base.option", {anonymous = true})
                    json.showmenu()
                """
            )
        }.editor {
            val view = project.testImportLookup().viewAt(xmakeFile, identifiers("json").last())
            assertEquals(listOf("json"), view.importedNames)
            assertEquals("core.base.json", view.resolveReceiverModule("json")?.modulePathText)
            assertEquals("""import("core.base.json")""", view.receiverImportCall("json")?.text)
            assertEquals("core.base.option", view.importedModules.single { "json" in it.captureNames }.modulePathText)
        }
    }

    fun testRepeatedAliasUsesTheLatestVisibleImportAtEachUse() {
        code {
            targetHook(
                body = """
                    import("core.base.json", {alias = "shared"})
                    shared.encode({})
                    import("core.base.option", {alias = "shared"})
                    shared.showmenu()
                    import("core.base.semver", {alias = "shared"})
                    shared.new("1.0.0")
                    import("core.base.option", {alias = "shared"})
                    shared.showmenu()
                """
            )
        }.editor {
            val lookup = project.testImportLookup()
            val uses = identifiers("shared")
            val paths = listOf("core.base.json", "core.base.option", "core.base.semver", "core.base.option")
            assertEquals(paths, uses.map { lookup.findReceiverModule(xmakeFile, "shared", it)?.modulePathText })
            val calls = identifiers("import")
            assertEquals(calls.map { it.textOffset }, uses.map {
                lookup.viewAt(xmakeFile, it).receiverImportCall("shared")?.textOffset
            })
        }
    }
}
