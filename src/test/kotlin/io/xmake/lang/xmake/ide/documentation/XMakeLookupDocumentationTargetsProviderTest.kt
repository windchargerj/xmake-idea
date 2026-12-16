package io.xmake.lang.xmake.ide.documentation

import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.platform.backend.documentation.DocumentationResult
import com.intellij.platform.backend.documentation.LookupElementDocumentationTargetProvider
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntry
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry
import io.xmake.lang.xmake.ide.completion.candidates.XMakeCompletionCandidate
import io.xmake.lang.xmake.ide.completion.lookup.XMakeLookupElementFactory
import io.xmake.project.language.XMakeApiParamSignature

/** The documentation shown for an API offered in the completion lookup. */
class XMakeLookupDocumentationTargetsProviderTest : XMakeTestCase() {

    private val provider = XMakeLookupDocumentationTargetsProvider()

    fun testAnApiOnOfferIsDocumentedForTheScopeTheLookupIsIn() {
        val file = configureXMakeLua("""option("fast", function () set_show""" )

        val target = provider.documentationTarget(file, offered("set_showmenu"), file.textLength)

        assertEquals("option.set_showmenu", target!!.computePresentation().presentableText)
        assertTrue(target.computeDocumentation() is DocumentationResult.Documentation)
    }

    fun testAnApiTheScopeRefusesHasNoDocumentation() {
        val file = configureXMakeLua("""target("demo", function () set_show""")

        assertNull(provider.documentationTarget(file, offered("set_showmenu"), file.textLength))
    }

    fun testAnItemThatIsNotAnApiHasNoDocumentation() {
        val file = configureXMakeLua("")

        assertNull(provider.documentationTarget(file, LookupElementBuilder.create("demo"), 0))
    }

    fun testAnItemOfTheRealLookupIsDocumentedThroughThePlatform() {
        configureXMakeLua(
            """
            target("demo", function ()
                add_f<caret>
            end)
            """.trimIndent()
        )
        myFixture.completeBasic()
        val offeredItem = requireNotNull(myFixture.lookupElements?.single { it.lookupString == "add_files" })

        val target = LookupElementDocumentationTargetProvider.EP_NAME.extensionList
            .firstNotNullOfOrNull { it.documentationTarget(myFixture.file, offeredItem, myFixture.caretOffset) }

        assertEquals("target.add_files", target!!.computePresentation().presentableText)
    }

    /** `add` is a method of every instance; the lookup documents the one it offered, not the
     *  first API of that name the catalog lists. */
    fun testAnApiOnOfferIsDocumentedAsTheOneOfferedNotItsNamesake() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    target:add("x")
                end)
            target_end()
            """.trimIndent()
        )

        val offered = project.xmakeAnalysis.catalog.findByName("add").single { it.fullName == "target:add" }
        val offset = file.text.indexOf("add(")
        val target = provider.documentationTarget(
            file,
            XMakeLookupElementFactory.completion(XMakeCompletionCandidate.Api(offered.toApiCompletionEntry())),
            offset,
        )

        assertEquals("target:add", target!!.computePresentation().presentableText)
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
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    target:fileconfig("src/a.c")
                end)
            target_end()
            """.trimIndent()
        )

        val offered = project.xmakeAnalysis.catalog.findByName("fileconfig").single { it.fullName == "target:fileconfig" }
        val offset = file.text.indexOf("fileconfig(")
        val target = provider.documentationTarget(
            file,
            XMakeLookupElementFactory.completion(XMakeCompletionCandidate.Api(offered.toApiCompletionEntry())),
            offset,
        ) as XMakeApiDocumentationTarget

        assertTrue(
            target.buildHtml(),
            target.buildHtml().startsWith("<div class='definition'><p><code>fileconfig(sourcefile, opt)</code></p></div>"),
        )
    }

    /** The API of the option scope that carries [name]. */
    private fun offered(name: String): LookupElementBuilder {
        val api = project.xmakeAnalysis.catalog.apiDeclarationModels().single { it.name == name && it.displayText == "option" }
        return XMakeLookupElementFactory.completion(
            XMakeCompletionCandidate.Api(
                ApiCompletionEntry(api, insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES)
            )
        )
    }
}
