package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase

/**
 * Visible-name coverage for imported modules.
 *
 * These assertions keep only the visible-name behavior directly implied by
 * xmake import forms such as configured aliases, default short names, and
 * anonymous imports suppressing those default names.
 *
 * Inherited-import behavior lives in [ImportInheritedExposureTest].
 */
class ImportVisibleNamesTest : XMakeTestCase() {

    fun testTracksConfiguredAliasAndDefaultVisibleName() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "js"})
                    import("core.base.option")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("js").fromImport("core.base.json")
                .visibleName("json").isNotVisible()
                .visibleName("option").fromImport("core.base.option")
        }
    }

    fun testAnonymousImportDoesNotExposeDefaultName() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {anonymous = true})
                    import("core.base.option", {anonymous = true})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").isNotVisible()
                .visibleName("option").isNotVisible()
        }
    }

    fun testDuplicateImportsPreserveAllVisibleNamesForSameModule() {
        code {
            """
            target("demo")
                on_load(function (target)
                    local json1 = import("core.base.json")
                    local json2 = import("core.base.json")
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json1").isUnqualifiedFrom("core.base.json")
                .visibleName("json2").isUnqualifiedFrom("core.base.json")
                .visibleName("json").isUnqualifiedFrom("core.base.json")
        }
    }

    fun testAliasRootDirDoesNotExposeOriginalModulePathAsVisibleName() {
        code {
            file("mods/a/hello.lua", luaModule("greet"))

            """
            target("demo")
                on_load(function (target)
                    import("hello", {rootdir = "mods/a", alias = "h"})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("h").fromImport("hello")
            visibleModule("h").exposesApis("greet")
            visibleName("hello").isNotVisible()
        }
    }
}
