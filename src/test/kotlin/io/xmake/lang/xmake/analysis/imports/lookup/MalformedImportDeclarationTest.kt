package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase

/** A malformed import or `add_imports` declaration leaves the valid ones resolvable. */
class MalformedImportDeclarationTest : XMakeTestCase() {

    fun testEmptyImportPathKeepsValidImportsResolvable() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("")
                    import("core.base.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").fromImport("core.base.json")
        }
    }

    fun testNonStringAddImportsCreatesNoBinding() {
        code {
            """
            target("demo")
                add_imports(true)
                on_load(function (target)
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testNonStringAddImportsItemKeepsValidItemsResolvable() {
        code {
            """
            target("demo")
                add_imports({"core.base.json", true, "core.base.option"})
                on_load(function (target)
                    json.encode({})
                    option.showmenu()
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").fromAddImports("core.base.json")
                .visibleName("option").fromAddImports("core.base.option")
        }
    }

    fun testDynamicAddImportsItemCreatesNoBinding() {
        code {
            """
            target("demo")
                local prefix = "core.base."
                add_imports({"core.base.json", prefix .. "core.base.option"})
                on_load(function (target)
                    json.encode({})
                    option.showmenu()
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").fromAddImports("core.base.json")
                .visibleName("option").isNotVisible()
        }
    }

    fun testDynamicAddImportsTableWrapperCreatesNoBinding() {
        code {
            """
            target("demo")
                add_imports(({"core.base.json"}).modules)
                on_load(function (target)
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").isNotVisible()
        }
    }
}
