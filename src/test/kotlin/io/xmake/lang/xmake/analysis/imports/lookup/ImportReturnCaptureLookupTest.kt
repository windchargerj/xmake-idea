package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase

/**
 * Import return-capture visible-name coverage exposed through the import lookup surface.
 */
class ImportReturnCaptureLookupTest : XMakeTestCase() {

    fun testTracksLocalImportReturnAlias() {
        code {
            """
            target("demo")
                on_load(function (target)
                    local optmod = import("core.base.option")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("optmod").isOnlyUnqualifiedFrom("core.base.option")
                .visibleName("option").fromImport("core.base.option")
        }
    }

    fun testAnonymousImportTracksOnlyLocalReturnAlias() {
        code {
            """
            target("demo")
                on_load(function (target)
                    local j = import("core.base.option", {anonymous = true})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("j").isOnlyUnqualifiedFrom("core.base.option")
                .visibleName("option").isNotVisible()
        }
    }

    fun testLocalImportCaptureSkipsLuaAttributesWhenMappingReturnSlots() {
        code {
            file("modules/a.lua", luaModule("from_a"))
            file("modules/b.lua", luaModule("from_b"))

            """
            target("demo")
                on_load(function (target)
                    local a <const>, b = import("modules.a"), import("modules.b")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("a").isUnqualifiedFrom("modules.a")
            visibleModule("a").exposesApis("from_a")
            visibleName("b").isUnqualifiedFrom("modules.b")
            visibleModule("b").exposesApis("from_b")
            visibleName("const").isNotVisible()
        }
    }

    fun testLocalJsonReturnCaptureStillCollected() {
        code {
            """
            target("demo")
                on_load(function (target)
                    local json = import("core.base.json")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").fromImport("core.base.json")
        }
    }

    fun testLocalImportReturnCaptureDoesNotSelfShadowInitializer() {
        code {
            """
            target("demo")
                on_load(function (target)
                    local import = import("core.base.json")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("import").isOnlyUnqualifiedFrom("core.base.json")
                .visibleName("json").fromImport("core.base.json")
        }
    }
}
