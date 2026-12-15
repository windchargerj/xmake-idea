package io.xmake.lang.xmake.ide.formatting

import com.intellij.psi.codeStyle.CodeStyleSettingsManager
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage

class XMakeFormattingModelTest : XMakeTestCase() {

    fun testReformatIndentsDomainStatements() {
        assertReformatted(
            before = """
            target("demo")
            set_kind("binary")
            add_files("src/*.c")
            target_end()
            """,
            expected = """
            target("demo")
                set_kind("binary")
                add_files("src/*.c")
            target_end()
            """
        )
    }

    fun testReformatIndentsMemberCallInsideTarget() {
        assertReformatted(
            before = """
            target("demo")
            target:set("kind", "shared")
            target_end()
            """,
            expected = """
            target("demo")
                target:set("kind", "shared")
            target_end()
            """
        )
    }

    fun testReformatIndentsScriptBodyInsideHook() {
        assertReformatted(
            before = """
            target("demo")
                on_load(function (target)
                print(target:name())
                end)
            target_end()
            """,
            expected = """
            target("demo")
                on_load(function(target)
                    print(target:name())
                end)
            target_end()
            """
        )
    }

    fun testReformatIndentsTargetInsideDynamicNamespace() {
        assertReformatted(
            before = """
            local ns = "dynamic"
            namespace(ns)
            target("demo")
            set_kind("binary")
            target_end()
            namespace_end()
            """,
            expected = """
            local ns = "dynamic"
            namespace(ns)
                target("demo")
                    set_kind("binary")
                target_end()
            namespace_end()
            """
        )
    }

    fun testReformatIndentsForBodyOnceInsideTarget() {
        assertReformatted(
            before = """
            target("demo")
            for _, name in ipairs({"pthread", "dl"}) do
            add_links(name)
            end
            target_end()
            """,
            expected = """
            target("demo")
                for _, name in ipairs({"pthread", "dl"}) do
                    add_links(name)
                end
            target_end()
            """
        )
    }

    fun testReformatIndentsForBodyOnceInsideHook() {
        assertReformatted(
            before = """
            target("demo")
                on_load(function (target)
                for _, name in ipairs({"pthread", "dl"}) do
                add_links(name)
                end
                end)
            target_end()
            """,
            expected = """
            target("demo")
                on_load(function(target)
                    for _, name in ipairs({"pthread", "dl"}) do
                        add_links(name)
                    end
                end)
            target_end()
            """
        )
    }

    /** With tabs the text completion writes for a level, one tab, is what reformat leaves:
     *  a statement two levels deep inside a namespace keeps two tabs. */
    fun testReformatIndentsTwoLevelsInsideNamespaceWithTabs() {
        withIndentOptions(change = { it.USE_TAB_CHARACTER = true }) {
            assertReformatted(
                before = """
                namespace("tools")
                target("demo")
                set_kind("binary")
                target_end()
                namespace_end()
                """,
                expected = "namespace(\"tools\")\n\ttarget(\"demo\")\n\t\tset_kind(\"binary\")\n\ttarget_end()\nnamespace_end()",
            )
        }
    }

    /** A tab size the indent size does not divide leaves the rest of the level in spaces:
     *  two levels take eight columns, two tabs and the remaining two spaces. */
    fun testReformatIndentsTwoLevelsByTheTabSizeInForce() {
        withIndentOptions(
            change = {
                it.USE_TAB_CHARACTER = true
                it.TAB_SIZE = 3
            },
        ) {
            assertReformatted(
                before = """
                namespace("tools")
                target("demo")
                set_kind("binary")
                target_end()
                namespace_end()
                """,
                expected = "namespace(\"tools\")\n\t target(\"demo\")\n\t\t  set_kind(\"binary\")\n\t target_end()\nnamespace_end()",
            )
        }
    }

    private fun withIndentOptions(
        change: (CommonCodeStyleSettings.IndentOptions) -> Unit,
        run: () -> Unit,
    ) {
        val indentOptions = requireNotNull(
            CodeStyleSettingsManager.getSettings(project)
                .getCommonSettings(XMakeLanguage.INSTANCE).indentOptions
        )
        val useTab = indentOptions.USE_TAB_CHARACTER
        val tabSize = indentOptions.TAB_SIZE
        change(indentOptions)
        try {
            run()
        } finally {
            indentOptions.USE_TAB_CHARACTER = useTab
            indentOptions.TAB_SIZE = tabSize
        }
    }

    private fun assertReformatted(before: String, expected: String) {
        code { before }.formatting {
            documentIs(expected)
        }
    }
}
