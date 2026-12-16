package io.xmake.lang.xmake.ide.parameterinfo

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall

/** The bare parameter name shown in front of each argument of an API call; the platform's inlay presentation adds the colon (`kind: "binary"`). */
class XMakeParameterNameHintsProviderTest : XMakeTestCase() {

    private val provider = XMakeParameterNameHintsProvider()

    fun testNamesTheArgumentWithItsParameter() {
        assertEquals(
            mapOf("\"binary\"" to "kind"),
            hintsOf("""set_kind("binary")""")
        )
    }

    fun testTableArgumentHintBelongsToTheTableAndNotANestedCall() {
        assertEquals(
            mapOf("""{helper("inner")}""" to "kind"),
            hintsOf("""set_kind{helper("inner")}"""),
        )
    }

    fun testOnlyTheCallInTheIndexReceivesItsOwnHint() {
        assertEquals(
            mapOf("\"binary\"" to "kind"),
            hintsOf("""handlers[set_kind("binary")]("outer")"""),
        )
    }

    fun testNamesEveryFixedParameter() {
        assertEquals(
            mapOf("\"build.warning\"" to "policy", "true" to "value"),
            hintsOf("""set_policy("build.warning", true)""")
        )
    }

    fun testNamesOnlyTheFirstValueOfAParameterThatTakesMany() {
        assertEquals(
            mapOf("\"c99\"" to "languages"),
            hintsOf("""set_languages("c99", "cxx17")""")
        )
    }

    fun testLeavesOutAnArgumentAlreadyNamedLikeTheParameter() {
        assertEquals(emptyMap<String, String>(), hintsOf("""set_kind(kind)"""))
    }

    fun testLeavesOutACallback() {
        assertEquals(
            emptyMap<String, String>(),
            hintsOf("""on_load(function (target) end)""")
        )
    }

    fun testNamesTheValuesAfterThePropertyNameOfAnInstanceCall() {
        assertEquals(
            mapOf("\"binary\"" to "kind"),
            hintsOf("""on_load(function (target) target:set("kind", "binary") end)""")
        )
    }

    fun testNamesNothingForAUserFunction() {
        assertEquals(
            emptyMap<String, String>(),
            hintsOf("""local function notify(message) end notify("done")""")
        )
    }

    fun testOnlyTheCallBeforeGlobalReplacementGetsAParameterName() {
        val hints = hintsOf(
            """
            set_kind("binary")
            function set_kind(left, right) end
            set_kind("left", "right")
            """.trimIndent(),
        )
        assertEquals(mapOf("\"binary\"" to "kind"), hints)
    }

    private fun hintsOf(code: String): Map<String, String> {
        val file = configureXMakeLua(code)
        val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
        val argumentAt = calls.flatMap { it.arguments }.associate { it.textRange.startOffset to it.text }
        return calls
            .flatMap { provider.getParameterHints(it, file) }
            .associate { argumentAt.getValue(it.offset) to it.text }
    }
}
