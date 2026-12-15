package io.xmake.lang.xmake.ide.documentation

import io.xmake.lang.XMakeTestCase
import java.nio.file.Files
import java.nio.file.Paths

/** Quick-doc targets for catalog API calls (deep-dive step 6). */
class XMakeCatalogDocumentationTargetsTest : XMakeTestCase() {

    fun testHoverOnCatalogApiCallProducesDocsTarget() {
        configureXMakeLua(
            """
            target("demo")
                set_ki<caret>nd("binary")
            target_end()
            """.trimIndent()
        )
        val provider = XMakeCatalogDocumentationTargetsProvider()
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
        val provider = XMakeCatalogDocumentationTargetsProvider()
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
        val provider = XMakeCatalogDocumentationTargetsProvider()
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
        val provider = XMakeCatalogDocumentationTargetsProvider()
        val targets = provider.documentationTargets(myFixture.file, myFixture.caretOffset)

        assertTrue(
            "local variable hover must not produce an API docs target: $targets",
            targets.isEmpty(),
        )
    }

    /** The IDE reaches [XMakeCatalogDocumentationTargetsProvider] through the
     *  `platform.backend.documentation.targetProvider` extension point `plugin.xml` registers,
     *  which a fixture does not load; that registration is what puts the page in front of the
     *  user, so its presence is asserted here rather than the platform's lookup. */
    fun testTheProviderIsRegisteredForThePlatformToFind() {
        val pluginXml = Files.readString(
            Paths.get("src", "main", "resources", "META-INF", "plugin.xml"),
        )

        assertTrue(
            "the catalog documentation provider must stay on the platform extension point",
            "<platform.backend.documentation.targetProvider " +
                "implementation=\"io.xmake.lang.xmake.ide.documentation.XMakeCatalogDocumentationTargetsProvider\"/>"
                in pluginXml,
        )
        assertTrue(
            "the lookup documentation provider must stay on the platform extension point",
            "<platform.backend.documentation.lookupElementTargetProvider " +
                "implementation=\"io.xmake.lang.xmake.ide.documentation.XMakeLookupDocumentationTargetsProvider\"/>"
                in pluginXml,
        )
    }
}
