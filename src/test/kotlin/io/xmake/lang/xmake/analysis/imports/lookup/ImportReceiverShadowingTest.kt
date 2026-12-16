package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.identifiers.ReferenceTarget
import io.xmake.lang.xmake.analysis.imports.importsAt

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

    fun testLocalCaptureShadowsTheReceiverWithoutRebindingIt() {
        code {
            targetHook(
                body = """
                    import("core.base.json")
                    local json = import("core.base.option", {anonymous = true})
                    json.get("mode")
                    json.encode({})
                """
            )
        }.editor {
            val view = xmakeFile.importsAt(identifiers("json").last())
            assertEquals(listOf("json"), view.importedNames)
            assertEquals("core.base.json", view.resolveReceiverModule("json")?.modulePathText)
            assertEquals("""import("core.base.json")""", view.resolveReceiver("json")?.declaration?.text)
            assertEquals("core.base.option", view.importedModules.single { "json" in it.captureNames }.modulePathText)

            val member = IdentifierReferenceQuery.resolve(identifiers("get").single()) as ReferenceTarget.Api
            assertEquals("core.base.option.get", member.api.fullName)
            assertNull(IdentifierReferenceQuery.resolve(identifiers("encode").single()))
        }
    }

    fun testRepeatedAliasUsesTheLatestVisibleImportAtEachUse() {
        code {
            targetHook(
                body = """
                    import("core.base.json", {alias = "shared"})
                    shared.encode({})
                    import("core.base.option", {alias = "shared"})
                    shared.get("mode")
                    import("core.base.semver", {alias = "shared"})
                    shared.new("1.0.0")
                    import("core.base.option", {alias = "shared"})
                    shared.get("mode")
                """
            )
        }.editor {
            val uses = identifiers("shared")
            val paths = listOf("core.base.json", "core.base.option", "core.base.semver", "core.base.option")
            val receivers = uses.map { requireNotNull(xmakeFile.importsAt(it).resolveReceiver("shared")) }
            assertEquals(paths, receivers.map { it.modulePath.value })
            assertEquals(identifiers("import").map { it.textOffset }, receivers.map { it.declaration?.textOffset })
            val calls = identifiers("encode", "get", "new").map { call ->
                val target = IdentifierReferenceQuery.resolve(call) as ReferenceTarget.Api
                target.api.fullName
            }
            assertEquals(
                listOf("core.base.json.encode", "core.base.option.get", "core.base.semver.new", "core.base.option.get"),
                calls,
            )
        }
    }
}
