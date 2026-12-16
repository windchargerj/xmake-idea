package io.xmake.lang.xmake.ide.documentation

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.arguments.ArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.DocumentedSignatures
import io.xmake.lang.xmake.analysis.catalog.testProjectApiIndex
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.project.language.XMakeApiParamSignature

/** The quick-doc page of an API: its call signature and what xmake-docs states about it. */
class XMakeApiDocumentationHtmlTest : XMakeTestCase() {

    fun testThePageShowsTheSignatureTheSummaryAndEachParameter() {
        val api = api("target.set_strip")

        assertEquals(
            "<div class='definition'><p><code>set_strip(strip: string)</code></p></div>" +
                "<p>Strip target symbols</p>" +
                "<p><b>Parameters</b></p>" +
                "<p><code>strip</code> <code>string</code>" +
                "<br>Strip mode string, optional values: debug, all" +
                "<br>Values: debug | all</p>" +
                "<p style=\"color:gray\">${documentedSource(api)}</p>",
            page(api),
        )
    }

    /** The quick-doc popup sizes itself to the page, and a table asks for more width than the
     *  text does (`XMakeApiDocumentationLayoutTest` measures both). */
    fun testThePageCarriesNoTable() {
        for (fullName in listOf("target.set_strip", "add_requires", "get_config")) {
            val html = page(api(fullName))

            assertFalse("$fullName: a table asks the popup for width the text does not need", "<table" in html)
            assertFalse("$fullName: a cell would line the text up in a table", "<td" in html)
        }
    }

    fun testThePageListsTheKeysOfTheTrailingTableAfterTheParameters() {
        val html = page(api("add_requires"))

        assertTrue(html, html.startsWith("<div class='definition'><p><code>add_requires(packages: string|array)</code></p></div>"))
        assertTrue(
            html,
            "<p><b>Options</b></p>" +
                "<p><code>optional</code> <code>boolean</code>" +
                "<br>Set as optional package, boolean value</p>" +
                "<p><code>system</code> <code>boolean</code>" +
                "<br>Disable system package detection, boolean value</p>" in html,
        )
        assertTrue(html, "<p><code>configs</code> <code>table</code><br>Package-specific configuration table</p>" in html)
    }

    fun testThePageStatesTheReturnTypeTwice() {
        val html = page(api("get_config"))

        assertTrue(html, html.startsWith("<div class='definition'><p><code>get_config(name: string): string|boolean|number</code></p></div>"))
        assertTrue(
            html,
            "<p><b>Returns</b></p><p><code>string|boolean|number</code></p>" in html,
        )
    }

    fun testAScriptApiIsShownWithTheCallbackItTakes() {
        val html = page(api("toolchain.on_load"))

        assertTrue(
            html,
            "<div class='definition'><p><code>on_load(script: function (toolchain) | string)</code></p></div>" +
                "<p><b>Parameters</b></p>" +
                "<p><code>script</code> <code>function (toolchain) | string</code>" +
                "<br>Load script function with toolchain parameter, or a string referring to a sibling <code>.lua</code> file" in html,
        )
    }

    fun testThePageShowsAMarkupLinkByItsText() {
        val html = page(api("target.set_warnings"))

        assertTrue(html, "Visibility setting, see Visibility Settings for details" in html)
        assertFalse(html, "#visibility" in html)
    }

    fun testAnApiTheDocsDoNotDescribeIsShownByTheShapeOfItsXmakeType() {
        publishRuntimeApiTypes("target.after_load" to "script")
        val api = api("target.after_load")

        assertEquals(
            "<div class='definition'><p><code>after_load(script)</code></p></div>" +
                "<p style=\"color:gray\">source: xmake runtime · ${api.displayText}</p>",
            page(api),
        )
    }

    fun testAnApiNoSourceDescribesIsShownByItsFullName() {
        val api = api("target.after_load")

        assertEquals(
            "<div class='definition'><p><code>${api.fullName}</code></p></div>" +
                "<p style=\"color:gray\">source: xmake runtime · ${api.displayText}</p>",
            page(api),
        )
    }

    fun testAScopedEntryWithoutASummaryGoesFromTheSignatureToItsSections() {
        val html = page(api("package.add_configs"))

        assertTrue(html, html.startsWith("<div class='definition'><p><code>add_configs(name: string)</code></p></div><p><b>Parameters</b></p>"))
        assertTrue(
            html,
            "<p><code>readonly</code> <code>boolean</code>" +
                "<br>Prevent the modification of the configuration value</p>" in html,
        )
    }

    fun testAnEntryThatOnlyNamesItsParametersHasNoSection() {
        val api = requireNotNull(project.xmakeAnalysis.catalog.findByName("target_end").firstOrNull()) { "Missing test API: target_end" }

        assertEquals(
            "<div class='definition'><p><code>target_end()</code></p></div>" +
                "<p style=\"color:gray\">${documentedSource(api)}</p>",
            page(api),
        )
    }

    /** The page of an instance method takes its parameters from the running xmake, which the
     *  documentation does not describe, and says so. */
    fun testAnInstanceMethodIsShownWithTheParametersTheRunningXmakeNames() {
        publishXMakeApis(
            recordedApis {
                it.copy(
                    signatures = mapOf(
                        "target:fileconfig" to XMakeApiParamSignature(nparams = 3, params = listOf("self", "sourcefile", "opt")),
                    ),
                )
            },
        )
        val api = api("target:fileconfig")

        val html = XMakeApiDocumentationHtml.of(api, ArgumentCatalog.installedVersion(project), project)

        assertTrue(html, html.startsWith("<div class='definition'><p><code>fileconfig(sourcefile, opt)</code></p></div>"))
        assertTrue(html, "source: xmake runtime · ${api.displayText}</p>" in html)
    }

    /** The page names the xmake its snapshot transcribes: a value it lists is offered only to
     *  an xmake at least as new. */
    fun testThePageNamesTheXmakeItsSnapshotTranscribes() {
        val api = api("target.set_strip")

        assertTrue(page(api).contains("source: xmake-docs snapshot for xmake ${DocumentedSignatures.baselineVersion} · ${api.displayText}"))
    }

    fun testTextIsEscapedAndKeepsItsCodeSpans() {
        assertEquals(
            "a &amp; b &lt;c&gt; &quot;d&quot; <code>e</code> f",
            XMakeApiDocumentationHtml.text("""a & b <c> "d" `e` [f](#g)"""),
        )
    }

    private fun documentedSource(api: ApiModel): String =
        "source: xmake-docs snapshot for xmake ${DocumentedSignatures.baselineVersion} · ${api.displayText}"

    private fun api(fullName: String): ApiModel =
        requireNotNull(project.testProjectApiIndex().findByFullName(fullName)) { "Missing test API: $fullName" }

    private fun page(api: ApiModel): String =
        XMakeApiDocumentationHtml.of(api, ArgumentCatalog.installedVersion(project))
}
