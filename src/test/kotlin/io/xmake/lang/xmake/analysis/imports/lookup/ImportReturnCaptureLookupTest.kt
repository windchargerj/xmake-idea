package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase

/**
 * Import return-capture visible-name coverage exposed through the import lookup surface.
 */
class ImportReturnCaptureLookupTest : XMakeTestCase() {

    fun testTracksLocalImportReturnAlias() {
        code {
            targetHook(body = """local optmod = import("core.base.option")""")
        }.imports {
            visibleName("optmod").isOnlyUnqualifiedFrom("core.base.option")
                .visibleName("option").fromImport("core.base.option")
        }
    }

    fun testAnonymousImportTracksOnlyLocalReturnAlias() {
        code {
            targetHook(body = """local j = import("core.base.option", {anonymous = true})""")
        }.imports {
            visibleName("j").isOnlyUnqualifiedFrom("core.base.option")
                .visibleName("option").isNotVisible()
        }
    }

    fun testLocalImportCaptureSkipsLuaAttributesWhenMappingReturnSlots() {
        code {
            file("modules/a.lua", luaModule("from_a"))
            file("modules/b.lua", luaModule("from_b"))

            targetHook(body = """local a <const>, b = import("modules.a"), import("modules.b")""")
        }.imports {
            visibleName("a").fromImport("modules.a")
            assertTrue(rawImportedModuleView("a").hasReturnCapture)
            visibleModule("a").exposesApis("from_a")
            visibleName("b").fromImport("modules.b")
            assertTrue(rawImportedModuleView("b").hasReturnCapture)
            visibleModule("b").exposesApis("from_b")
            visibleName("const").isNotVisible()
        }
    }

    fun testCaptureSlotsBindIndependentlyOfModuleBasenames() {
        code {
            targetHook(
                body = """
                    local first <const>, second = import("core.base.json"), import("core.base.option")
                    second.<caret>showmenu()
                """
            )
        }.atCaret().imports {
            visibleName("first").isOnlyUnqualifiedFrom("core.base.json")
                .visibleName("second").isOnlyUnqualifiedFrom("core.base.option")
                .visibleName("json").fromImport("core.base.json")
                .visibleName("option").fromImport("core.base.option")
                .visibleName("const").isNotVisible()
        }
    }

    fun testLocalJsonReturnCaptureStillCollected() {
        code {
            targetHook(body = """local json = import("core.base.json")""")
        }.imports {
            visibleName("json").fromImport("core.base.json")
            assertTrue(rawImportedModuleView("json").hasReturnCapture)
        }
    }

    fun testLocalImportReturnCaptureDoesNotSelfShadowInitializer() {
        code {
            targetHook(body = """local import = import("core.base.json")""")
        }.imports {
            visibleName("import").isOnlyUnqualifiedFrom("core.base.json")
                .visibleName("json").fromImport("core.base.json")
        }
    }
}
