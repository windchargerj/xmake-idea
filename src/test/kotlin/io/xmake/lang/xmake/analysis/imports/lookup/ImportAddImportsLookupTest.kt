package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase

/**
 * Lookup-view integration coverage for add_imports declarations.
 */
class ImportAddImportsLookupTest : XMakeTestCase() {

    fun testSameTargetKeepsItsImportUnderEitherNamespace() {
        code {
            """
            if enabled() then namespace("tools") end
            target("demo")
                add_imports("core.base.json")
                on_load(function (t) ${caret}json.encode({}) end)
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").fromAddImports("core.base.json")
        }
    }

    fun testUnknownRootsAllowTargetLocalImportsButDoNotProveRootInheritance() {
        val entries = (1..40).joinToString("\n") { """if enabled($it) then namespace("n$it") end""" }
        code {
            entries + "\n" + """
            add_imports("core.base.json")
            namespace("nested")
                target("demo")
                    add_imports("core.base.option")
                    on_load(function (t) ${caret}json.encode({}) end)
                target_end()
            namespace_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").isNotVisible()
            visibleName("option").fromAddImports("core.base.option")
        }
    }

    fun testNamespaceImportsReachOnlyTargetsInThatNamespace() {
        code {
            """
            add_imports("core.base.json")
            namespace("tools")
                add_imports("core.base.option")
                target("demo")
                    on_load(function (t) ${caret}option.showmenu() end)
                target_end()
            namespace_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").isNotVisible()
            visibleName("option").fromAddImports("core.base.option")
        }
    }

    fun testGlobalImportDoesNotFollowATargetThatMayBeInANamespace() {
        code {
            """
            add_imports("core.base.json")
            if enabled() then namespace("tools") end
            target("demo")
                on_load(function (t) ${caret}json.encode({}) end)
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testAnImportOnOnlyOneBranchDoesNotBindTheOtherBranch() {
        code {
            """
            target("demo")
                if enabled() then
                    add_imports("core.base.json")
                else
                    on_load(function (t) ${caret}json.encode({}) end)
                end
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testConditionalImportBindsWithinItsBranchButNotAfterTheJoin() {
        code {
            """
            target("demo")
                if true then add_imports("core.base.option") end
                if enabled() then
                    add_imports("core.base.json")
                    on_load(function (t) json.encode({}) end)
                end
                after_load(function (t) json.encode({}) end)
            target_end()
            """
        }.editor {
            val uses = identifiers("json")
            assertEquals(2, uses.size)
            importsAt(uses.first()).visibleName("json").fromAddImports("core.base.json")
            importsAt(uses.last()).visibleName("json").isNotVisible()
            importsAt(uses.last()).visibleName("option").fromAddImports("core.base.option")
        }
    }

    fun testLocalDeclarationShadowsAddImportsCollection() {
        code {
            """
            target("demo")
                local add_imports = function()
                end
                add_imports("core.base.json")
                on_load(function (target)
                    ${caret}json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testIgnoresUnsupportedTaskAddImports() {
        code {
            """
            task("demo")
                add_imports("core.base.json")
                on_run(function ()
                    ${caret}json.encode({})
                end)
            task_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testTracksSupportedAddImportsBinding() {
        code {
            """
            target("demo")
                add_imports("core.base.json")
                on_load(function (target)
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").fromAddImports("core.base.json")
        }
    }

    fun testAddImportsAppliesToHookEvenWhenDeclaredAfterHook() {
        code {
            """
            target("demo")
                on_load(function (target)
                    ${caret}json.encode({})
                end)
                add_imports("core.base.json")
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").fromAddImports("core.base.json")
        }
    }

    fun testTargetAddImportsIsLimitedToItsOwnTarget() {
        code {
            """
            target("first")
                add_imports("core.base.json")
                on_load(function (target)
                    json.encode({})
                end)
            target_end()
            target("second")
                on_load(function (target)
                    json.encode({})
                end)
            target_end()
            """
        }.editor {
            val uses = identifiers("json")
            assertEquals(2, uses.size)
            importsAt(uses.first()).visibleName("json").fromAddImports("core.base.json")
            importsAt(uses.last()).visibleName("json").isNotVisible()
        }
    }

    fun testRootAddImportsAppliesToTargetHook() {
        code {
            """
            add_imports("core.base.json")

            target("demo")
                on_load(function (target)
                    ${caret}json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").fromAddImports("core.base.json")
        }
    }

    fun testRootAddImportsDoesNotApplyToOptionHook() {
        code {
            """
            add_imports("core.base.json")

            option("demo")
                on_check(function (option)
                    ${caret}json.encode({})
                end)
            option_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testAnonymousOptionAddImportsDoesNotApplyToTargetHook() {
        code {
            """
            option()
                add_imports("core.base.json")
            option_end()

            target("demo")
                on_load(function (target)
                    ${caret}json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.atCaret().imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testTracksSupportedAddImportsArrayBindings() {
        code {
            """
            target("demo")
                add_imports({"core.base.json", "core.base.option"})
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

    fun testDynamicAddImportsDoesNotCreateBinding() {
        code {
            """
            target("demo")
                local prefix = ""
                add_imports(prefix .. "core.base.json")
                on_load(function (target)
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            visibleName("json").isNotVisible()
        }
    }

    fun testTracksSupportedAddImportsAcrossOptionRuleAndPackageDomains() {
        val cases = listOf(
            """
            option("demo")
                add_imports("core.base.json")
                on_check(function (option)
                    ${caret}json.encode({})
                end)
            option_end()
            """.trimIndent(),
            """
            rule("demo")
                add_imports("core.base.json")
                on_load(function (target)
                    ${caret}json.encode({})
                end)
            rule_end()
            """.trimIndent(),
            """
            package("demo")
                add_imports("core.base.json")
                on_load(function (package)
                    ${caret}json.encode({})
                end)
            package_end()
            """.trimIndent()
        )

        cases.forEach { source ->
            code { source }.atCaret().imports {
                visibleName("json").fromAddImports("core.base.json")
            }
        }
    }
}
