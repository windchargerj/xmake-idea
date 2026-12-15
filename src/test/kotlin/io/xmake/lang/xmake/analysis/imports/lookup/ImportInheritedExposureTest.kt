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
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").isNotVisible()
                .visibleName("_super").fromImport("core.base.json")
                .importsExactly("core.base.json")
                .inheritsExactly("core.base.json")
                .importedModule("core.base.json").hasReceiverNames("_super")
        }
    }

    fun testAnonymousInheritBindsNothing() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true, anonymous = true})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("_super").isNotVisible()
                .visibleName("json").isNotVisible()
                .inheritsExactly("core.base.json")
                .importedModule("core.base.json").hasNoReceiverNames()
        }
    }

    fun testInheritIgnoresTheAlias() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true, alias = "j"})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("j").isNotVisible()
                .visibleName("_super").fromImport("core.base.json")
        }
    }

    fun testALaterInheritRebindsSuper() {
        code {
            """
            target("demo")
                on_load(function (target)
                    inherit("core.base.json")
                    inherit("core.base.semver")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("_super").fromImport("core.base.semver")
        }
    }

    fun testInheritedApiExposuresTrackShadowedDuplicates() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true})
                    import("core.base.json", {inherit = true})
                    encode({})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            inheritedApi("encode").isExposedAs(
                primary = "core.base.json.encode",
                shadowed = listOf("core.base.json.encode"),
            )
        }
    }

    fun testImportLookupExposesLookupViewAtLocation() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true})
                    enc<caret>ode({})
                end)
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            inheritedApi("encode").isExposedAs(primary = "core.base.json.encode")
        }
    }

    fun testInheritedApiExposuresTrackConflictsAcrossModules() {
        code {
            file("modules/alpha.lua", luaModule("shared"))
            file("modules/beta.lua", luaModule("shared"))

            """
            target("demo")
                on_load(function (target)
                    import("alpha", {rootdir = "modules", inherit = true})
                    import("beta", {rootdir = "modules", inherit = true})
                    shared()
                end)
            target_end()
            """.trimIndent()
        }.imports {
            inheritedApi("shared").isExposedAs(
                primary = "alpha.shared",
                conflicts = listOf("beta.shared"),
            )
        }
    }

    fun testInheritShorthandFeedsCentralInheritedModuleExposure() {
        code {
            """
            target("demo")
                on_load(function (target)
                    inherit("core.base.json")
                end)
            target_end()
            """.trimIndent()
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

                function json.encode()
                end
                """.trimIndent()
            )

            """
            target("demo")
                on_load(function (target)
                    import("modules.corepack.json", {inherit = true})
                    encode({})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            // Official source: import.lua skips module.interface fallback when opt.inherit is true.
            inheritedApi("encode").isNotExposed()
        }
    }
}
