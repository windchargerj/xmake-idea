package io.xmake.lang.xmake.ide.settings

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.arguments.XMakeApiParameter
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsSignatures
import io.xmake.lang.xmake.analysis.catalog.testProjectApiIndex
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry
import io.xmake.lang.xmake.ide.documentation.XMakeApiDocumentationHtml
import io.xmake.lang.xmake.ide.parameterinfo.XMakeCallParameters
import io.xmake.lang.xmake.ide.parameterinfo.XMakeParameterNameHintsProvider
import io.xmake.lang.xmake.language.XMakeExperimentalSettings

/** The call shapes transcribed from xmake-docs answer behind a switch: on, an API's parameters,
 *  its documented values and the keys of its trailing table are the editor's; off, the editor
 *  says only what xmake itself answers. The quick documentation names the call either way. */
class XMakeDocumentedCallsSwitchTest : XMakeTestCase() {

    // JUnit builds the test before setUp() starts the IDE; the service exists only then.
    private lateinit var settings: XMakeExperimentalSettings

    override fun setUp() {
        super.setUp()
        settings = XMakeExperimentalSettings.getInstance()
    }

    override fun tearDown() {
        try {
            settings.loadState(XMakeExperimentalSettings.State())
        } finally {
            super.tearDown()
        }
    }

    fun testTheDocumentedCallShapesAnswerWhileTheSwitchIsOn() {
        assertEquals(listOf(XMakeApiParameter("kind", "string")), XMakeApiSignatures.parameters("set_kind", null, null))
        assertEquals("(kind: string)", api("target.set_kind").toApiCompletionEntry().signature)
        assertEquals(mapOf("\"binary\"" to "kind"), hintsOf("""set_kind("binary")"""))
        assertNotNull(XMakeApiSignatures.documentedValues("set_kind", "target", 0, XMakeDocsSignatures.baselineVersion))
        assertTrue(XMakeDocsSignatures.optionsFor("add_requires", null, XMakeDocsSignatures.baselineVersion).isNotEmpty())
    }

    fun testSwitchedOffNoCallNamesAParameter() {
        settings.documentedCalls(false)

        assertNull(XMakeApiSignatures.parameters("set_kind", null, null))
        assertNull(XMakeApiSignatures.parameters(api("target.set_kind")))
        assertNull(api("target.set_kind").toApiCompletionEntry().signature)
        assertNull(XMakeApiSignatures.documentedValues("set_kind", "target", 0, XMakeDocsSignatures.baselineVersion))
        assertTrue(XMakeDocsSignatures.optionsFor("add_requires", null, XMakeDocsSignatures.baselineVersion).isEmpty())
    }

    fun testSwitchedOffNoParameterNameIsDrawn() {
        settings.documentedCalls(false)

        assertEquals(emptyMap<String, String>(), hintsOf("""set_kind("binary")"""))

        val file = configureXMakeLua("""target("core") set_kind("binary") target_end()""")
        val call = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single { it.calleeName == "set_kind" }
        val argumentList = PsiTreeUtil.findChildOfType(call, LuaArgs::class.java)!!

        assertTrue(XMakeCallParameters.of(argumentList).isEmpty())
    }

    fun testTheQuickDocumentationKeepsNamingTheCall() {
        settings.documentedCalls(false)

        assertEquals("set_kind(kind: string)", XMakeApiSignatures.render(api("target.set_kind")))
        assertTrue(XMakeApiDocumentationHtml.of(api("target.set_kind"), XMakeDocsSignatures.installedXMakeVersion(project)).contains("kind"))
    }

    fun testTheChoiceIsStoredAndOnIsTheDefault() {
        assertTrue(settings.documentedCalls)

        settings.documentedCalls(false)
        assertEquals(XMakeExperimentalSettings.State(documentedCalls = false), settings.state)

        settings.loadState(XMakeExperimentalSettings.State())
        assertTrue(settings.documentedCalls)
    }

    private fun api(fullName: String): ApiModel =
        requireNotNull(project.testProjectApiIndex().findByFullName(fullName)) { "Missing test API: $fullName" }

    /** The parameter names drawn in front of the arguments, by argument text. */
    private fun hintsOf(code: String): Map<String, String> {
        val file = configureXMakeLua(code)
        val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
        val argumentAt = calls.flatMap { it.arguments }.associate { it.textRange.startOffset to it.text }
        return calls
            .flatMap { XMakeParameterNameHintsProvider().getParameterHints(it, file) }
            .associate { argumentAt.getValue(it.offset) to it.text }
    }
}
