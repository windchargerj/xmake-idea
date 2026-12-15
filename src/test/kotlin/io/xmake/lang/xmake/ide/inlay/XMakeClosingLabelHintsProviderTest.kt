package io.xmake.lang.xmake.ide.inlay

import com.intellij.testFramework.utils.inlays.declarative.DeclarativeInlayHintsProviderTestCase

/** The name of a scope behind the call that closes it, as the editor renders it. The tests run
 *  the editor's own inlay pass: a hint in the expectation is a hint on the screen. */
class XMakeClosingLabelHintsProviderTest : DeclarativeInlayHintsProviderTestCase() {

    private val provider = XMakeClosingLabelHintsProvider()

    fun testNamesTheScopeBehindItsClosingCall() = hints(
        """
        target("core")
            set_kind("binary")
        target_end()/*<#  core #>*/
        """.trimIndent(),
    )

    fun testNamesEveryScopeOfAFile() = hints(
        """
        option("unicode")
            set_default(true)
        option_end()/*<#  unicode #>*/
        target("app")
            add_files("src/*.cpp")
        target_end()/*<#  app #>*/
        """.trimIndent(),
    )

    fun testNamesEachScopeOfANest() = hints(
        """
        namespace("app")
            target("core")
                set_kind("binary")
            target_end()/*<#  core #>*/
        namespace_end()/*<#  app #>*/
        """.trimIndent(),
    )

    fun testLeavesAScopeOfOneLineAlone() =
        hints("""option("unicode") set_default(true) option_end()""")

    fun testLeavesANameComputedAtRunTimeAlone() = hints(
        """
        namespace(name)
            target("core")
                set_kind("binary")
            target_end()/*<#  core #>*/
        namespace_end()
        """.trimIndent(),
    )

    fun testLeavesAnUnnamedScopeAlone() = hints(
        """
        target()
            set_kind("binary")
        target_end()
        """.trimIndent(),
    )

    fun testLeavesAScopeThatIsStillOpenAlone() = hints(
        """
        target("core")
            set_kind("binary")
        """.trimIndent(),
    )

    fun testTheLabelSitsBehindTheSemicolonOfTheClosingStatement() = hints(
        """
        target("core")
            set_kind("binary")
        target_end();/*<#  core #>*/
        """.trimIndent(),
    )

    fun testAHookThatEndsIsNoScopeAndGetsNoLabel() = hints(
        """
        target("core")
            on_load(function(target)
                return
            end)
        target_end()/*<#  core #>*/
        """.trimIndent(),
    )

    private fun hints(expected: String) {
        doTestProvider("xmake.lua", expected, provider, testMode = DeclarativeInlayHintsProviderTestCase.ProviderTestMode.SIMPLE)
    }
}
