package io.xmake.lang.xmake.ide.navigation.breadcrumbs

import com.intellij.ui.breadcrumbs.BreadcrumbsUtil
import com.intellij.xml.breadcrumbs.PsiFileBreadcrumbsCollector
import io.xmake.lang.XMakeTestCase

/** The path the bar shows above the editor, from the file to the caret. */
class XMakeBreadcrumbsProviderTest : XMakeTestCase() {

    fun testTheCaretInsideAScopeNamesTheFileAndTheScope() {
        assertEquals(
            listOf("xmake.lua", "target core"),
            crumbsAt("""target("core") set_kind("binary") <caret>add_files("src/*.c") target_end()"""),
        )
    }

    fun testTheCaretOutsideEveryScopeNamesTheFileAlone() {
        assertEquals(
            listOf("xmake.lua"),
            crumbsAt("""set_project("demo") <caret>set_version("1.0")""")
        )
    }

    fun testTheCaretOnTheClosingCallStillNamesTheScope() {
        assertEquals(
            listOf("xmake.lua", "target core"),
            crumbsAt("""target("core") set_kind("binary") <caret>target_end()""")
        )
    }

    fun testAScopeInsideANamespaceNamesBoth() {
        assertEquals(
            listOf("xmake.lua", "namespace app", "target core"),
            crumbsAt(
                """
                namespace("app")
                    target("core")
                        <caret>set_kind("binary")
                    target_end()
                namespace_end()
                """.trimIndent(),
            ),
        )
    }

    fun testAHookInsideAScopeIsACrumbOfItsOwn() {
        assertEquals(
            listOf("xmake.lua", "target core", "on_load"),
            crumbsAt(
                """
                target("core")
                    on_load(function(target)
                        <caret>target:set("kind", "binary")
                    end)
                target_end()
                """.trimIndent(),
            ),
        )
    }

    fun testAFunctionDeclarationIsACrumbOfItsOwn() {
        assertEquals(
            listOf("xmake.lua", "helper"),
            crumbsAt("""local function helper(message) <caret>print(message) end"""),
        )
    }

    fun testAMemberFunctionDeclarationKeepsItsQualifiedName() {
        assertEquals(
            listOf("xmake.lua", "mod.tool"),
            crumbsAt("""function mod.tool() <caret>return end"""),
        )
    }

    fun testAnUnnamedScopeNamesItsKindAlone() {
        assertEquals(
            listOf("xmake.lua", "target"),
            crumbsAt("""target() <caret>set_kind("binary") target_end()"""),
        )
    }

    fun testANameComputedAtRunTimeIsNoPartOfTheCrumb() {
        assertEquals(
            listOf("xmake.lua", "namespace", "target core"),
            crumbsAt("""local name = "app" namespace(name) <caret>target("core") target_end() namespace_end()"""),
        )
    }

    fun testTheCaretOnAnOpeningCallNamesThatScope() {
        assertEquals(
            listOf("xmake.lua", "namespace app", "target core"),
            crumbsAt(
                """
                namespace("app")
                    <caret>target("core")
                        set_kind("binary")
                    target_end()
                namespace_end()
                """.trimIndent(),
            ),
        )
    }

    fun testTheCaretOnTheNameOfAnOpeningCallNamesThatScope() {
        assertEquals(
            listOf("xmake.lua", "target core"),
            crumbsAt("""target(<caret>"core") set_kind("binary") target_end()"""),
        )
    }

    fun testAShadowedScopeCallProducesNoScopeCrumb() {
        assertEquals(
            listOf("xmake.lua"),
            crumbsAt(
                """
                local function target(name)
                    return name
                end
                target(<caret>"x")
                """.trimIndent(),
            ),
        )
    }

    fun testAFunctionInsideAScopeNamesEveryLevel() {
        assertEquals(
            listOf("xmake.lua", "namespace app", "target core", "helper"),
            crumbsAt(
                """
                namespace("app")
                    target("core")
                        local function helper()
                            <caret>print("x")
                        end
                    target_end()
                namespace_end()
                """.trimIndent(),
            ),
        )
    }

    /** xmake ends the scope that is open when the next one of the same kind starts, so a scope
     *  written inside its own kind is a sibling and the bar says so. */
    fun testAScopeInsideTheSameKindOfScopeIsASibling() {
        assertEquals(
            listOf("xmake.lua", "target second"),
            crumbsAt(
                """
                target("first")
                    set_kind("binary")
                <caret>target("second")
                    set_kind("shared")
                target_end()
                """.trimIndent(),
            ),
        )
    }

    fun testRegisteredProviderNamesTheFile() {
        val file = configureXMakeLua("""target("core")""")
        val provider = requireNotNull(BreadcrumbsUtil.getInfoProvider(file.language))

        assertTrue(file.language in provider.languages)
        assertTrue(provider.acceptElement(file))
        assertEquals("xmake.lua", provider.getElementInfo(file))
    }

    /** A scope and a function stay pinned above the editor while scrolled; the file's first line
     *  would be pinned for nothing. */
    @Suppress("UnstableApiUsage")
    fun testAScopeAndAFunctionArePinnedAndTheFileIsNot() {
        val file = configureXMakeLua(
            """
            target("core")
                local function helper()
                    <caret>return
                end
            target_end()
            """.trimIndent(),
        )
        val provider = requireNotNull(BreadcrumbsUtil.getInfoProvider(file.language))
        val leaf = requireNotNull(file.findElementAt(myFixture.caretOffset))
        val function = requireNotNull(provider.getParent(leaf))
        val scope = requireNotNull(provider.getParent(function))

        assertEquals("helper", provider.getElementInfo(function))
        assertEquals("target core", provider.getElementInfo(scope))
        assertSame(file, provider.getParent(scope))
        assertTrue(provider.acceptStickyElement(function))
        assertTrue(provider.acceptStickyElement(scope))
        assertFalse(provider.acceptStickyElement(file))
    }

    /** The crumbs the editor's own collector draws for the caret. */
    private fun crumbsAt(code: String): List<String> {
        val file = configureXMakeLua(code)
        val editor = myFixture.editor
        val crumbs = PsiFileBreadcrumbsCollector(project)
            .computeCrumbs(requireNotNull(file.virtualFile), editor.document, editor.caretModel.offset, true)
        return crumbs.map { it.text }
    }
}
