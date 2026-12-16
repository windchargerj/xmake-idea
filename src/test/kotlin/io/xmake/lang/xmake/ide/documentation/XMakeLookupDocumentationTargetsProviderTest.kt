package io.xmake.lang.xmake.ide.documentation

import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.platform.backend.documentation.DocumentationResult
import com.intellij.platform.backend.documentation.LookupElementDocumentationTargetProvider
import io.xmake.lang.XMakeTestCase
import io.xmake.project.language.XMakeApiParamSignature

/** The documentation shown for an API offered in the completion lookup. */
class XMakeLookupDocumentationTargetsProviderTest : XMakeTestCase() {

    fun testAnOptionLookupItemHasDocumentationOnlyInItsOwnScope() {
        configureXMakeLua("""option("fast", function () set_<caret>""")
        val item = lookupItem("set_showmenu")
        val docs = requireNotNull(documentationFor(item))

        assertEquals("option.set_showmenu", docs.computePresentation().presentableText)
        assertTrue(docs.computeDocumentation() is DocumentationResult.Documentation)

        configureXMakeLua("""target("demo", function () set_show<caret>""")
        assertNull(documentationFor(item))
    }

    fun testAnItemThatIsNotAnApiHasNoDocumentation() {
        configureXMakeLua("")
        assertNull(documentationFor(LookupElementBuilder.create("demo")))
    }

    fun testAnItemOfTheRealLookupIsDocumentedThroughThePlatform() {
        configureXMakeLua(
            """
            target("demo", function ()
                add_f<caret>
            end)
            """.trimIndent()
        )
        val target = requireNotNull(documentationFor(lookupItem("add_files")))
        assertEquals("target.add_files", target.computePresentation().presentableText)
    }

    /** `add` is a method of every instance; the lookup documents the one it offered, not the
     *  first API of that name the catalog lists. */
    fun testAnApiOnOfferIsDocumentedAsTheOneOfferedNotItsNamesake() {
        code { targetHook(body = "target:<caret>") }.editor {
            val target = requireNotNull(documentationFor(lookupItem("add")))
            assertEquals("target:add", target.computePresentation().presentableText)
        }
    }

    /** The page of a selected lookup item names the parameters the running xmake reflects,
     *  the way the hover page does. */
    fun testThePageOfASelectedLookupItemNamesTheReflectedParameters() {
        publishXMakeApis(
            recordedApis { apis ->
                apis.copy(
                    signatures = mapOf(
                        "target:fileconfig" to XMakeApiParamSignature(nparams = 3, params = listOf("self", "sourcefile", "opt")),
                    ),
                )
            },
        )
        code { targetHook(body = "target:<caret>") }.editor {
            val target = documentationFor(lookupItem("fileconfig"))
            val html = (target as XMakeApiDocumentationTarget).buildHtml()
            assertTrue(html, html.startsWith("<div class='definition'><p><code>fileconfig(sourcefile, opt)</code></p></div>"))
        }
    }

    private fun lookupItem(name: String): LookupElement {
        val items = requireNotNull(myFixture.completeBasic()) { "Expected a lookup offering $name" }
        return items.single { it.lookupString == name }
    }

    private fun documentationFor(item: LookupElement) =
        LookupElementDocumentationTargetProvider.EP_NAME.extensionList
            .firstNotNullOfOrNull { it.documentationTarget(myFixture.file, item, myFixture.caretOffset) }
}
