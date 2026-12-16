package io.xmake.lang.xmake.ide.completion.insert

import com.intellij.application.options.CodeStyle
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage

/**
 * Editor insertion behavior for xmake.lua completion.
 *
 * These cases verify how selected items are inserted into the buffer without
 * re-testing parser isolation or insertion behavior.
 */
class XMakeCompletionEditorInsertionTest : XMakeTestCase() {

    fun testFunctionCompletionInsertionAddsCallParens() {
        assertCompletionInsertion(
            code = "set_ki<caret>",
            expectedText = "set_kind()"
        )
    }

    fun testLocalFunctionCompletionInsertionAddsCallParens() {
        assertCompletionInsertion(
            code = """
            target("demo")
                on_load(function (target)
                    local function make_value()
                    end
                    make_<caret>
                end)
            """,
            lookupString = "make_value",
            expectedText = """
            target("demo")
                on_load(function (target)
                    local function make_value()
                    end
                    make_value()
                end)
            """
        )
    }

    fun testHookCompletionInsertionExpandsToCallbackBlock() {
        assertCompletionInsertion(
            code = """
            target("demo")
                set_kind("binary")
                on_lo<caret>
            target_end()
            """,
            lookupString = "on_load",
            expectedText = """
            target("demo")
                set_kind("binary")
                on_load(function (target)

                end)
            target_end()
            """
        )
    }

    fun testHookCompletionInsertionInOptionUsesTheDocumentedReceiver() {
        assertCompletionInsertion(
            code = """
            option("demo")
                on_che<caret>
            option_end()
            """,
            lookupString = "on_check",
            expectedText = """
            option("demo")
                on_check(function (option)

                end)
            option_end()
            """
        )
    }

    fun testHookCompletionInsertionInToolchainUsesTheDocumentedReceiver() {
        assertCompletionInsertion(
            code = """
            toolchain("demo")
                on_lo<caret>
            toolchain_end()
            """,
            lookupString = "on_load",
            expectedText = """
            toolchain("demo")
                on_load(function (toolchain)

                end)
            toolchain_end()
            """
        )
    }

    fun testHookCompletionInsertionInTaskTakesNoParameters() {
        assertCompletionInsertion(
            code = """
            task("demo")
                on_ru<caret>
            task_end()
            """,
            lookupString = "on_run",
            expectedText = """
            task("demo")
                on_run(function ()

                end)
            task_end()
            """
        )
    }

    fun testHookCompletionInsertionInRuleSharesTheTargetReceiver() {
        assertCompletionInsertion(
            code = """
            rule("demo")
                on_lo<caret>
            rule_end()
            """,
            lookupString = "on_load",
            expectedText = """
            rule("demo")
                on_load(function (target)

                end)
            rule_end()
            """
        )
    }

    fun testHookCompletionInsertionInPackageNamesThePackage() {
        assertCompletionInsertion(
            code = """
            package("demo")
                on_lo<caret>
            package_end()
            """,
            lookupString = "on_load",
            expectedText = """
            package("demo")
                on_load(function (package)

                end)
            package_end()
            """
        )
    }

    fun testConditionalPackageDoesNotChooseBetweenPackageAndTargetHookParameters() {
        assertCompletionInsertion(
            code = """
            if is_plat("linux") then package("demo") end
            on_lo<caret>
            """,
            lookupString = "on_load",
            expectedText = """
            if is_plat("linux") then package("demo") end
            on_load(function ()

            end)
            """,
        )
    }

    fun testConditionalTargetKeepsTheHookParameterSharedWithDescriptionScope() {
        assertCompletionInsertion(
            code = """
            if is_plat("linux") then target("demo") end
            on_lo<caret>
            """,
            lookupString = "on_load",
            expectedText = """
            if is_plat("linux") then target("demo") end
            on_load(function (target)

            end)
            """,
        )
    }

    fun testDomainEndCompletionInsertionAddsCallParens() {
        assertCompletionInsertion(
            code = """
            target("demo")
                target_<caret>
            """,
            lookupString = "target_end",
            expectedText = """
            target("demo")
            target_end()
            """
        )
    }

    fun testStructuralEntryCompletionInsertionCreatesFormattedTargetBlock() {
        assertCompletionInsertion(
            code = "tar<caret>",
            lookupString = "target",
            expectedText = """
            target("")
                
            target_end()
            """,
            expectedCaretOffset = "target(\"".length
        )
    }

    fun testModuleFunctionCompletionInsertionAddsCallParens() {
        assertCompletionInsertion(
            code = "math.ab<caret>",
            lookupString = "abs",
            expectedText = "math.abs()"
        )
    }

    fun testStructuralEntryCompletionInsertionClosesCurrentDomainBeforeSiblingBlock() {
        assertCompletionInsertion(
            code = """
            target("demo")
                tar<caret>
            """,
            lookupString = "target",
            expectedText = """
            target("demo")
            target_end()

            target("")
                
            target_end()
            """,
            expectedCaretOffset = """
            target("demo")
            target_end()

            target("
            """.trimIndent().length,
        )
    }

    fun testSiblingDoesNotCloseAnOptionOpenedOnlyOnOneBranch() {
        val condition = """if is_plat("linux") then option("f") end"""
        assertCompletionInsertion(
            code = "$condition\ntar<caret>",
            lookupString = "target",
            expectedText = "$condition\ntarget(\"\")\n    \ntarget_end()",
            expectedCaretOffset = "$condition\ntarget(\"".length,
        )
    }

    fun testSiblingKeepsNamespaceIndentWithoutClosingAConditionalTarget() {
        val prefix = """
            namespace("tools")
                if is_plat("linux") then target("demo") end
        """.trimIndent()
        assertCompletionInsertion(
            code = "$prefix\n    opt<caret>\nnamespace_end()",
            lookupString = "option",
            expectedText = "$prefix\n    option(\"\")\n        \n    option_end()\nnamespace_end()",
            expectedCaretOffset = "$prefix\n    option(\"".length,
        )
    }

    fun testSiblingDoesNotChooseBetweenDifferentOpenConfigurations() {
        val condition = """
            if is_plat("linux") then
                option("linux")
            else
                target("other")
            end
        """.trimIndent()
        assertCompletionInsertion(
            code = "$condition\ntar<caret>",
            lookupString = "target",
            expectedText = "$condition\ntarget(\"\")\n    \ntarget_end()",
        )
    }

    fun testSiblingClosesAnOptionOpenedOnEveryBranch() {
        val condition = """
            if is_plat("linux") then
                option("linux")
            else
                option("other")
            end
        """.trimIndent()
        assertCompletionInsertion(
            code = "$condition\ntar<caret>",
            lookupString = "target",
            expectedText = "$condition\noption_end()\n\ntarget(\"\")\n    \ntarget_end()",
        )
    }

    /** A scope the project's xmake registers, such as `xpack`, completes next to a scope the
     *  way the built-in ones do. */
    fun testAScopeRegisteredAtRuntimeCompletesNextToAScope() {
        publishRuntimeApiTypes(
            "xpack.set_title" to "values",
            projectScopeKinds = listOf("option", "package", "rule", "target", "task", "toolchain", "xpack"),
            projectDescriptionLoaded = true,
        )

        assertCompletionInsertion(
            code = """
            target("demo")
                xp<caret>
            """,
            lookupString = "xpack",
            expectedText = """
            target("demo")
            target_end()

            xpack("")
                
            xpack_end()
            """,
            expectedCaretOffset = """
            target("demo")
            target_end()

            xpack("
            """.trimIndent().length,
        )
    }

    fun testStructuralEntryCompletionInsertionUsesDynamicNamespaceIndentation() {
        assertCompletionInsertion(
            code = """
            local ns = "dynamic"
            namespace(ns)
                tar<caret>
            namespace_end()
            """,
            lookupString = "target",
            expectedText = listOf(
                "local ns = \"dynamic\"",
                "namespace(ns)",
                "    target(\"\")",
                "        ",
                "    target_end()",
                "namespace_end()"
            ).joinToString("\n"),
            expectedCaretOffset = """
            local ns = "dynamic"
            namespace(ns)
                target("
            """.trimIndent().length,
        )
    }

    /** With tabs the completion writes one tab per level: the text reformat leaves. */
    fun testStructuralEntryCompletionInsertionWritesTabIndentInsideNamespace() {
        withIndentOptions(change = { it.USE_TAB_CHARACTER = true }) {
            assertCompletionInsertion(
                code = """
                namespace("tools")
                tar<caret>
                """,
                lookupString = "target",
                expectedText = listOf(
                    "namespace(\"tools\")",
                    "\ttarget(\"\")",
                    "\t\t",
                    "\ttarget_end()"
                ).joinToString("\n"),
            )
        }
    }

    /** A tab size the indent size does not divide leaves the rest of the level in spaces:
     *  two levels take eight columns, two tabs and the remaining two spaces. */
    fun testStructuralEntryCompletionInsertionWritesTheTabSizeInForce() {
        withIndentOptions(
            change = {
                it.USE_TAB_CHARACTER = true
                it.TAB_SIZE = 3
            },
        ) {
            assertCompletionInsertion(
                code = """
                namespace("tools")
                tar<caret>
                """,
                lookupString = "target",
                expectedText = listOf(
                    "namespace(\"tools\")",
                    "\t target(\"\")",
                    "\t\t  ",
                    "\t target_end()"
                ).joinToString("\n"),
            )
        }
    }

    fun testInstanceMethodCompletionInsertionAddsCallParens() {
        assertCompletionInsertion(
            code = """
            target("demo")
                on_load(function (target)
                    target:na<caret>
                end)
            """,
            lookupString = "name",
            expectedText = """
            target("demo")
                on_load(function (target)
                    target:name()
                end)
            """
        )
    }

    fun testOffersInstanceMethodCompletionForVerifiedHookReceiver() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:na<caret>
                end)
            """.trimIndent()
        }.completion {
            shows("name")
        }
    }

    fun testTargetHookCompletionInsertionExpandsToCallbackBlock() {
        assertCompletionInsertion(
            code = """
            target("abc")
                on_bu<caret>
            target_end()
            """,
            lookupString = "on_build",
            expectedText = """
            target("abc")
                on_build(function (target)

                end)
            target_end()
            """
        )
    }

    fun testTargetBuildcmdHookCompletionInsertionExpandsToCallbackBlock() {
        assertCompletionInsertion(
            code = """
            target("abc")
                on_buildcmd_fi<caret>
            target_end()
            """,
            lookupString = "on_buildcmd_file",
            expectedText = """
            target("abc")
                on_buildcmd_file(function (target, batchcmds, sourcefile, opt)

                end)
            target_end()
            """
        )
    }

    fun testPackageComponentHookCompletionInsertionExpandsToCallbackBlock() {
        assertCompletionInsertion(
            code = """
            package("abc")
                on_com<caret>
            package_end()
            """,
            lookupString = "on_component",
            expectedText = """
            package("abc")
                on_component(function (package, component)

                end)
            package_end()
            """
        )
    }

    fun testRuleBuildFilesHookCompletionInsertionExpandsToCallbackBlock() {
        assertCompletionInsertion(
            code = """
            rule("abc")
                on_build_f<caret>
            rule_end()
            """,
            lookupString = "on_build_files",
            expectedText = """
            rule("abc")
                on_build_files(function (target, sourcebatch, opt)

                end)
            rule_end()
            """
        )
    }

    fun testImportSegmentCompletionInsertionExtendsStringLiteral() {
        assertCompletionInsertion(
            code = """
            target("demo")
                on_load(function (target)
                    import("co<caret>")
                end)
            """,
            lookupString = "core",
            expectedText = """
            target("demo")
                on_load(function (target)
                    import("core")
                end)
            """
        )
    }

    private fun assertCompletionInsertion(
        code: String,
        expectedText: String,
        lookupString: String? = null,
        expectedCaretOffset: Int? = null
    ) {
        this.code { code }.completionInsertion(select = lookupString) {
            documentIs(expectedText)
            expectedCaretOffset?.let(::caretAt)
        }
    }

    private fun withIndentOptions(
        change: (CommonCodeStyleSettings.IndentOptions) -> Unit,
        run: () -> Unit,
    ) {
        val indentOptions = requireNotNull(
            CodeStyle.getSettings(project)
                .getCommonSettings(XMakeLanguage.INSTANCE).indentOptions
        )
        val useTab = indentOptions.USE_TAB_CHARACTER
        val tabSize = indentOptions.TAB_SIZE
        try {
            change(indentOptions)
            run()
        } finally {
            indentOptions.USE_TAB_CHARACTER = useTab
            indentOptions.TAB_SIZE = tabSize
        }
    }
}
