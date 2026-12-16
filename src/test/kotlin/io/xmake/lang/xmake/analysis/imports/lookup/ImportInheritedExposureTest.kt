package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase

/**
 * Inherited import exposure coverage for the central import lookup view.
 *
 * An inherited module joins the importing scope twice: its functions become reachable
 * unqualified, and the module itself is bound as `_super`, the name xmake gives an inherited
 * import that is not anonymous.
 */
class ImportInheritedExposureTest : XMakeTestCase() {

    fun testInheritBindsTheModuleAsSuper() {
        code {
            targetHook(body = """import("core.base.json", {inherit = true})""")
        }.imports {
            visibleName("json").isNotVisible()
                .visibleName("_super").fromImport("core.base.json")
                .importsExactly("core.base.json")
                .inheritsExactly("core.base.json")
                .importedModule("core.base.json").hasReceiverNames("_super")
        }
    }

    fun testAnonymousInheritExposesApisWithoutBindingAReceiver() {
        code {
            targetHook(body = """import("core.base.json", {inherit = true, anonymous = true})""")
        }.imports {
            visibleName("_super").isNotVisible()
                .visibleName("json").isNotVisible()
                .inheritsExactly("core.base.json")
                .inheritedApi("encode").isExposedAs(primary = "core.base.json.encode")
                .importedModule("core.base.json").hasNoReceiverNames()
        }
    }

    fun testInheritIgnoresTheAlias() {
        code {
            targetHook(body = """import("core.base.json", {inherit = true, alias = "j"})""")
        }.imports {
            visibleName("j").isNotVisible()
                .visibleName("_super").fromImport("core.base.json")
        }
    }

    fun testALaterInheritRebindsSuper() {
        code {
            targetHook(
                body = """
                    inherit("core.base.json")
                    inherit("core.base.semver")
                """
            )
        }.imports {
            visibleName("_super").fromImport("core.base.semver")
        }
    }

    fun testInheritedApiExposuresTrackShadowedDuplicates() {
        code {
            targetHook(
                body = """
                    import("core.base.json", {inherit = true})
                    import("core.base.json", {inherit = true})
                    encode({})
                """
            )
        }.imports {
            importsExactly("core.base.json").inheritsExactly("core.base.json")
            inheritedApi("encode").isExposedAs(
                primary = "core.base.json.encode",
                shadowed = listOf("core.base.json.encode"),
            )
        }
    }

    fun testImportLookupExposesLookupViewAtLocation() {
        code {
            targetHook(
                body = """
                    import("core.base.json", {inherit = true})
                    enc<caret>ode({})
                """
            )
        }.atCaret().imports {
            inheritedApi("encode").isExposedAs(primary = "core.base.json.encode")
        }
    }

    fun testInheritedApiExposuresTrackConflictsAcrossModules() {
        code {
            file("modules/alpha.lua", luaModule("shared"))
            file("modules/beta.lua", luaModule("shared"))

            targetHook(
                body = """
                    import("alpha", {rootdir = "modules", inherit = true})
                    import("beta", {rootdir = "modules", inherit = true})
                    shared()
                """
            )
        }.imports {
            inheritsExactly("alpha", "beta")
                .visibleName("_super").fromImport("beta")
            inheritedApi("shared").isExposedAs(
                primary = "alpha.shared",
                conflicts = listOf("beta.shared"),
            )
        }
    }

    fun testInheritShorthandFeedsCentralInheritedModuleExposure() {
        code {
            targetHook(body = """inherit("core.base.json")""")
        }.imports {
            inheritsExactly("core.base.json")
                .visibleName("_super").fromImport("core.base.json")
        }
    }

    fun testInheritedImportDoesNotUseParentInterfaceFallback() {
        code {
            file(
                "modules/corepack.lua",
                """
                json = {}
                function json.encode() end
                function callable() end
                """
            )

            targetHook(
                body = """
                    import("modules.corepack.json", {inherit = true})
                    import("modules.corepack.callable", {inherit = true})
                    encode({})
                """
            )
        }.imports {
            // Official source: import.lua skips module.interface fallback when opt.inherit is true.
            importsExactly().inheritsExactly()
                .visibleName("_super").isNotVisible()
                .inheritedApi("encode").isNotExposed()
        }
    }
}
