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
            targetHook(
                body = """
                    import("core.base.json", {alias = "js"})
                    import("core.base.option")
                """
            )
        }.imports {
            visibleName("js").fromImport("core.base.json")
                .visibleName("json").isNotVisible()
                .visibleName("option").fromImport("core.base.option")
        }
    }

    fun testAnonymousImportDoesNotExposeDefaultName() {
        code {
            targetHook(
                body = """
                    import("core.base.json", {anonymous = true})
                    import("core.base.option", {anonymous = true})
                """
            )
        }.imports {
            importsExactly("core.base.json", "core.base.option")
            importedModule("core.base.json").hasNoReceiverNames()
            importedModule("core.base.option").hasNoReceiverNames()
            visibleName("json").isNotVisible()
                .visibleName("option").isNotVisible()
        }
    }

    fun testDuplicateImportsPreserveAllVisibleNamesForSameModule() {
        code {
            targetHook(
                body = """
                    local json1 = import("core.base.json")
                    local json2 = import("core.base.json")
                """
            )
        }.imports {
            importsExactly("core.base.json")
                .visibleName("json1").isOnlyUnqualifiedFrom("core.base.json")
                .visibleName("json2").isOnlyUnqualifiedFrom("core.base.json")
                .visibleName("json").fromImport("core.base.json")
        }
    }

    fun testAliasRootDirDoesNotExposeOriginalModulePathAsVisibleName() {
        code {
            file("mods/a/hello.lua", luaModule("greet"))

            targetHook(body = """import("hello", {rootdir = "mods/a", alias = "h"})""")
        }.imports {
            visibleName("h").fromImport("hello")
            visibleModule("h").exposesApis("greet")
            visibleName("hello").isNotVisible()
        }
    }
}
