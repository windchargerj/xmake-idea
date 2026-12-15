package io.xmake.lang.xmake.ide.settings

import com.intellij.codeInsight.hints.HintInfo
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.utils.parameterInfo.MockCreateParameterInfoContext
import com.intellij.testFramework.utils.parameterInfo.MockUpdateParameterInfoContext
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.analysis.catalog.testProjectApiIndex
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry
import io.xmake.lang.xmake.ide.parameterinfo.XMakeCallParameters
import io.xmake.lang.xmake.ide.parameterinfo.XMakeParameterInfoHandler
import io.xmake.lang.xmake.ide.parameterinfo.XMakeParameterNameHintsProvider
import io.xmake.lang.xmake.language.XMakeExperimentalSettings
import io.xmake.project.language.XMakeApiParamSignature

/** The parameter names the running xmake reflects answer behind a switch: on, an instance
 *  method and a function of a builtin module name their arguments as the binary names them;
 *  off, the editor says what it said before the source existed. */
class XMakeReflectedParametersTest : XMakeTestCase() {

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

    fun testTheRunningXmakeNamesTheArgumentsOfAnInstanceMethod() {
        publishReflection()

        assertEquals(
            mapOf("\"core\"" to "name", "\"src/a.c\"" to "sourcefile", "{}" to "opt"),
            hintsOf(HOOK_WITH_FILECONFIG),
        )
        assertEquals("(sourcefile, opt)", api("target:fileconfig").toApiCompletionEntry(project = project).signature)
        assertEquals("fileconfig(sourcefile, opt)", XMakeApiSignatures.render(project, api("target:fileconfig")))
    }

    fun testAFunctionOfABuiltinModuleIsNamedTheSameWay() {
        publishReflection()

        assertEquals(
            mapOf("\"core\"" to "name", "\"log.txt\"" to "filepath", "\"w\"" to "mode"),
            hintsOf("""target("core") on_load(function (target) io.open("log.txt", "w") end) target_end()"""),
        )
        assertEquals("(filepath, mode, opt)", api("io.open").toApiCompletionEntry(project = project).signature)
    }

    fun testCtrlPListsWhatTheRunningXmakeNames() {
        publishReflection()

        val call = parameterInfo(
            """target("core") on_load(function (target) target:fileconfig(<caret>"src/a.c", {}) end) target_end()""",
        )

        assertEquals(listOf("sourcefile", "opt"), call.items)
        assertEquals(0, call.currentParameter)
    }

    fun testTheHintIsKnownByTheNameOfItsApi() {
        publishReflection()

        val file = configureXMakeLua(HOOK_WITH_FILECONFIG)
        val call = callsOf(file).single { it.calledFunction?.name == "fileconfig" }
        val info = XMakeParameterNameHintsProvider().getHintInfo(call, file) as HintInfo.MethodInfo

        assertEquals("target:fileconfig", info.fullyQualifiedName)
        assertEquals(listOf("sourcefile", "opt"), info.paramNames)
    }

    fun testAGetterTakesNoParameter() {
        publishReflection()

        val file = configureXMakeLua("""target("core") on_load(function (target) target:name() end) target_end()""")
        val call = callsOf(file).single { it.calledFunction?.name == "name" }

        assertTrue(parametersOf(call).isEmpty())
        assertEquals("()", api("target:name").toApiCompletionEntry(project = project).signature)
        assertEquals("name()", XMakeApiSignatures.render(project, api("target:name")))
        assertEquals(mapOf("\"core\"" to "name"), hintsOf("""target("core") on_load(function (target) target:name() end) target_end()"""))
    }

    fun testANameThatOnlyStandsForTheArgumentIsNotShown() {
        publishReflection()

        assertEquals(mapOf("\"core\"" to "name"), hintsOf("""target("core") on_load(function (target) path.join("a", "b") end) target_end()"""))
        assertNull(api("path.join").toApiCompletionEntry(project = project).signature)
    }

    fun testAVariadicMethodKeepsItsFixedNameAndTakesTheRest() {
        publishReflection()

        val parameters = XMakeApiSignatures.parameters(project, api("target:set")).orEmpty()

        assertEquals(listOf("name", "..."), parameters.map { it.name })
        assertTrue(XMakeApiSignatures.parameterAt(parameters, 3)?.takesTheRest == true)
        assertEquals("(name, ...)", api("target:set").toApiCompletionEntry(project = project).signature)
    }

    fun testTheRestKeepsTheNameTheDocumentationGivesIt() {
        publishReflection()

        assertEquals(
            mapOf("\"core\"" to "name", "\"x86_64\"" to "arch"),
            hintsOf("""target("core") on_load(function (target) target:is_arch("x86_64") end) target_end()"""),
        )
        assertEquals("is_arch(arch...: string)", XMakeApiSignatures.render(project, api("target:is_arch")))
    }

    fun testTheRestIsLeftUnnamedWhereNothingNamesIt() {
        publishReflection()

        assertEquals(
            mapOf("\"core\"" to "name"),
            hintsOf("""target("core") on_load(function (target) target:installdir("opt") end) target_end()"""),
        )
        assertEquals("installdir(...)", XMakeApiSignatures.render(project, api("target:installdir")))
    }

    fun testAReceiverThatIsNoInstanceNamesNothing() {
        publishReflection()

        assertEquals(
            emptyMap<String, String>(),
            hintsOf("""on_load(function () local target = {} target:fileconfig("src/a.c", {}) end)"""),
        )
    }

    fun testSwitchedOffTheEditorSaysWhatItSaidWithoutTheSource() {
        publishReflection()
        settings.reflectedParameters(false)

        // `target("core")` keeps its documented parameter; the method's arguments lose theirs.
        assertEquals(mapOf("\"core\"" to "name"), hintsOf(HOOK_WITH_FILECONFIG))
        listOf("target:fileconfig", "io.open", "target:name", "target:set").forEach { fullName ->
            assertEquals(
                fullName,
                XMakeApiSignatures.parameters(api(fullName)).orEmpty(),
                XMakeApiSignatures.parameters(project, api(fullName)).orEmpty(),
            )
            assertEquals(
                fullName,
                api(fullName).toApiCompletionEntry().signature,
                api(fullName).toApiCompletionEntry(project = project).signature,
            )
        }
    }

    fun testTheChoiceIsStoredAndOnIsTheDefault() {
        assertTrue(settings.reflectedParameters)

        settings.reflectedParameters(false)
        assertEquals(XMakeExperimentalSettings.State(documentedCalls = true, reflectedParameters = false), settings.state)

        settings.loadState(XMakeExperimentalSettings.State())
        assertTrue(settings.reflectedParameters)
    }

    /** What xmake 3.1.2 reflects for these functions, with `self` where the method has it. */
    private fun publishReflection() {
        publishXMakeApis(
            recordedApis { apis ->
                apis.copy(
                    signatures = mapOf(
                        "target:fileconfig" to signature("self", "sourcefile", "opt"),
                        "target:name" to signature("self"),
                        "target:set" to XMakeApiParamSignature(nparams = 2, isVararg = true, params = listOf("self", "name")),
                        "target:is_arch" to XMakeApiParamSignature(nparams = 1, isVararg = true, params = listOf("self")),
                        "target:installdir" to XMakeApiParamSignature(nparams = 1, isVararg = true, params = listOf("self")),
                        "io.open" to signature("filepath", "mode", "opt"),
                        "path.join" to XMakeApiParamSignature(nparams = 1, isVararg = true, params = listOf("p")),
                    ),
                )
            },
        )
    }

    private fun signature(vararg names: String): XMakeApiParamSignature =
        XMakeApiParamSignature(nparams = names.size, params = names.toList())

    private fun api(fullName: String): ApiModel =
        requireNotNull(project.testProjectApiIndex().findByFullName(fullName)) { "Missing test API: $fullName" }

    private fun callsOf(file: PsiFile): List<LuaFunctionCall> =
        PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).toList()

    private fun parametersOf(call: LuaFunctionCall): List<String> =
        XMakeCallParameters.of(PsiTreeUtil.findChildOfType(call, LuaArgs::class.java)!!).map { it.name }

    /** The parameter names drawn in front of the arguments, by argument text. */
    private fun hintsOf(code: String): Map<String, String> {
        val file = configureXMakeLua(code)
        val calls = callsOf(file)
        val argumentAt = calls.flatMap { it.arguments }.associate { it.textRange.startOffset to it.text }
        return calls
            .flatMap { XMakeParameterNameHintsProvider().getParameterHints(it, file) }
            .associate { argumentAt.getValue(it.offset) to it.text }
    }

    /** What Ctrl+P lists where the caret is, and the parameter it marks as the caret's. */
    private fun parameterInfo(code: String): ParameterInfoView {
        val file = configureXMakeLua(code)
        val handler = XMakeParameterInfoHandler()
        val create = MockCreateParameterInfoContext(myFixture.editor, file)
        val owner = handler.findElementForParameterInfo(create) ?: return ParameterInfoView(emptyList(), -1)
        val update = MockUpdateParameterInfoContext(myFixture.editor, file, create.itemsToShow)
        handler.updateParameterInfo(owner, update)
        return ParameterInfoView(create.itemsToShow?.map { it as String }.orEmpty(), update.getCurrentParameter())
    }

    private data class ParameterInfoView(val items: List<String>, val currentParameter: Int)

    private companion object {
        const val HOOK_WITH_FILECONFIG =
            """target("core") on_load(function (target) target:fileconfig("src/a.c", {}) end) target_end()"""
    }
}
