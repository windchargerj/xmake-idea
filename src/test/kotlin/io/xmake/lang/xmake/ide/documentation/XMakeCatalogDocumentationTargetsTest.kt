package io.xmake.lang.xmake.ide.documentation

import com.intellij.platform.backend.documentation.DocumentationTargetProvider
import com.intellij.platform.backend.documentation.LookupElementDocumentationTargetProvider
import io.xmake.lang.XMakeTestCase

/** Quick-doc targets for catalog API calls. */
class XMakeCatalogDocumentationTargetsTest : XMakeTestCase() {

    fun testHoverOnCatalogApiCallProducesDocsTarget() {
        configureXMakeLua(
            """
            target("demo")
                set_ki<caret>nd("binary")
            target_end()
            """.trimIndent()
        )
        val provider = registeredProvider()
        val targets = provider.documentationTargets(myFixture.file, myFixture.caretOffset)

        assertEquals(1, targets.size)
        val presentation = targets.single().computePresentation()
        assertTrue(
            "expected set_kind presentation, got ${presentation.presentableText}",
            "set_kind" in presentation.presentableText,
        )
    }

    fun testAHookInsideItsScopeIsDocumentedByTheEntryOfThatScope() {
        configureXMakeLua(
            """
            toolchain("msvc")
                on_lo<caret>ad(function (toolchain) end)
            toolchain_end()
            """.trimIndent()
        )
        val provider = registeredProvider()
        val target = provider.documentationTargets(myFixture.file, myFixture.caretOffset).single()

        assertEquals("toolchain.on_load", target.computePresentation().presentableText)
        val html = (target as XMakeApiDocumentationTarget).buildHtml()
        assertTrue(html, "on_load(script: function (toolchain) | string)" in html)
    }

    fun testQuickDocOmitsEnumsAndOptionsWhenInstalledXMakeIsOlderThanBaseline() {
        publishRuntimeApiTypes(xmakeVersion = "3.0.9")
        configureXMakeLua(
            """
            target("demo")
                set_st<caret>rip("debug")
            target_end()
            """.trimIndent(),
        )
        val provider = registeredProvider()
        val stripHtml = (provider.documentationTargets(myFixture.file, myFixture.caretOffset).single() as XMakeApiDocumentationTarget)
            .buildHtml()

        assertTrue(stripHtml, "set_strip(strip: string)" in stripHtml)
        assertTrue(stripHtml, "Strip target symbols" in stripHtml)
        assertTrue(stripHtml, "Strip mode string" in stripHtml)
        assertFalse(stripHtml, "Values: debug | all" in stripHtml)

        configureXMakeLua("""add_req<caret>uires("tbox")""")
        val requiresHtml = (provider.documentationTargets(myFixture.file, myFixture.caretOffset).single() as XMakeApiDocumentationTarget)
            .buildHtml()

        assertTrue(requiresHtml, "add_requires(packages: string|array)" in requiresHtml)
        assertTrue(requiresHtml, "<b>Parameters</b>" in requiresHtml)
        assertFalse(requiresHtml, "<b>Options</b>" in requiresHtml)
        assertFalse(requiresHtml, "optional" in requiresHtml)
    }

    fun testHoverOnLocalVariableProducesNoDocsTarget() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local lo<caret>cal_copy = target:name()
                end)
            target_end()
            """.trimIndent()
        )
        val provider = registeredProvider()
        val targets = provider.documentationTargets(myFixture.file, myFixture.caretOffset)

        assertTrue(
            "local variable hover must not produce an API docs target: $targets",
            targets.isEmpty(),
        )
    }

    private fun registeredProvider() =
        DocumentationTargetProvider.EP_NAME.extensionList.filterIsInstance<XMakeCatalogDocumentationTargetsProvider>().single()

    fun testTheProviderIsRegisteredForThePlatformToFind() {
        assertNotNull(registeredProvider())
        assertSize(
            1,
            LookupElementDocumentationTargetProvider.EP_NAME.extensionList.filterIsInstance<XMakeLookupDocumentationTargetsProvider>(),
        )
    }
}
