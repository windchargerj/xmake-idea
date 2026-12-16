package io.xmake.lang.xmake.ide.parameterinfo

import com.intellij.lang.parameterInfo.ParameterInfoHandler
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.testFramework.utils.parameterInfo.MockCreateParameterInfoContext
import com.intellij.testFramework.utils.parameterInfo.MockParameterInfoUIContext
import com.intellij.testFramework.utils.parameterInfo.MockUpdateParameterInfoContext
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall

/** Ctrl+P inside an API call: which parameters are listed and which one is
 *  highlighted, from the documented names or else the API's xmake type. */
class XMakeParameterInfoHandlerTest : XMakeTestCase() {

    private val handler = XMakeParameterInfoHandler()

    fun testDocumentedParametersHighlightTheArgumentUnderTheCaret() {
        val call = callAt("""target("demo") set_toolset("cc", <caret>"gcc") target_end()""")

        assertEquals(listOf("toolname: string", "tool: string"), call.items)
        val update = call.update()
        assertFalse(update.removed)
        assertEquals(1, update.currentParameter)
    }

    fun testEveryParameterIsOneHighlightedRow() {
        val call = callAt("""target("demo") set_toolset("cc", <caret>"gcc") target_end()""")

        call.items.forEach { parameter ->
            val ui = MockParameterInfoUIContext(call.owner)
            handler.updateUI(parameter, ui)

            assertEquals(parameter, ui.text)
            assertEquals(0, ui.getHighlightStart())
            assertEquals(parameter.length, ui.getHighlightEnd())
            assertTrue(ui.isUIComponentEnabled)
        }
    }

    fun testCaretBeforeAnArgumentBelongsToThatArgument() {
        val call = callAt("""target("demo") set_toolset("cc",<caret> "gcc") target_end()""")

        assertEquals(1, call.update().currentParameter)
    }

    fun testCaretRightBehindAnArgumentStaysOnIt() {
        val call = callAt("""target("demo") set_toolset("cc"<caret>, "gcc") target_end()""")

        assertEquals(0, call.update().currentParameter)
    }

    fun testAnArrayParameterStaysHighlightedBehindEveryArgumentItTakes() {
        val call = callAt("""target("demo") add_languages("c99", <caret>"c11", "c17") target_end()""")

        assertEquals(listOf("languages: string|array"), call.items)
        assertEquals(0, call.update().currentParameter)
    }

    fun testAnApiOfXmakesOwnShapeStaysHighlightedBehindEveryArgument() {
        publishRuntimeApiTypes("target.add_cleanfiles" to "paths")
        val call = callAt("""target("demo") add_cleanfiles("out", "bin", <caret>"dist") target_end()""")

        assertEquals(listOf("path..."), call.items)
        assertEquals(0, call.update().currentParameter)
    }

    fun testNoParameterIsHighlightedBehindTheLastFixedOne() {
        val call = callAt("""target("demo") set_toolset("cc", "gcc", <caret>"clang") target_end()""")

        assertEquals(listOf("toolname: string", "tool: string"), call.items)
        assertEquals(2, call.update().currentParameter)
    }

    fun testUndocumentedApiShowsTheShapeOfItsXmakeType() {
        publishRuntimeApiTypes("target.add_cleanfiles" to "paths")

        assertEquals(listOf("path..."), callAt("""target("demo") add_cleanfiles(<caret>"out") target_end()""").items)
    }

    fun testScriptApiShowsTheCallbackParameter() {
        publishRuntimeApiTypes("target.after_load" to "script")

        val call = callAt("""target("demo") after_load(<caret>function (target) end) target_end()""")

        assertEquals(listOf("script"), call.items)
        assertEquals(0, call.update().currentParameter)
    }

    fun testScriptApiTheDocsDescribeShowsTheCallbackItTakes() {
        val call = callAt("""target("demo") on_load(<caret>function (target) end) target_end()""")

        assertEquals(listOf("script: function (target)"), call.items)
    }

    fun testAHookInsideItsScopeIsShownWithTheParametersOfThatScope() {
        val call = callAt(
            """
            toolchain("msvc")
                on_load(<caret>function (toolchain) end)
            toolchain_end()
            """.trimIndent()
        )

        assertEquals(listOf("script: function (toolchain) | string"), call.items)
    }

    fun testInstanceFormShowsThePropertyParameters() {
        publishRuntimeApiTypes("target.set_kind" to "values")
        val call = callAt(
            """
            target("demo")
                on_load(function (target)
                    target:set("kind", <caret>"static")
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(listOf("name", "kind: string"), call.items)
        assertEquals(1, call.update().currentParameter)
    }

    fun testCaretOnTheMethodNameOfTheInstanceFormIsOnTheCall() {
        publishRuntimeApiTypes("target.set_kind" to "values")
        val call = callAt(
            """
            target("demo")
                on_load(function (target)
                    target:<caret>set("kind", "static")
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(listOf("name", "kind: string"), call.items)
        val update = call.update()
        assertFalse(update.removed)
        assertEquals(0, update.currentParameter)
    }

    fun testUserFunctionShowsNoHint() {
        val call = callAt("""local function greet(name) end greet(<caret>)""")

        assertNull(call.owner)
        assertTrue(call.items.isEmpty())
    }

    fun testLuaFunctionShadowingSetKindShowsNoXMakeHint() {
        val call = callAt("""local function set_kind(my_value) end set_kind(<caret>"binary")""")
        assertNull(call.owner)
    }

    fun testGlobalReplacementOnlyHidesHintsAfterItsDefinition() {
        val before = callAt("set_kind(<caret>'binary')\nfunction set_kind(left, right) end")
        assertEquals(listOf("kind: string"), before.items)
        assertNull(callAt("function set_kind(left, right) end\nset_kind(<caret>'a', 'b')").owner)
    }

    fun testRepeatedCallNeedsTheSameBuiltinOnEveryInvocation() {
        val helper = "function configure() set_kind(<caret>'binary') end"
        val stable = callAt("$helper\nconfigure()\nconfigure()")
        assertEquals(listOf("kind: string"), stable.items)
        val mixed = "$helper\nconfigure()\nfunction set_kind(value) end\nconfigure()"
        assertNull(callAt(mixed).owner)

        clearApiCatalog()
        assertEquals(listOf("kind: string"), callAt("set_kind(<caret>'binary')").items)
        assertNull(callAt(mixed).owner)
        assertNull(callAt("function set_kind(value) end\nset_kind(<caret>'lua')").owner)
    }

    fun testScriptHookCapturesLocalsButNotDescriptionGlobals() {
        val hook = """target("app") on_load(function (target) is_plat(<caret>"linux") end) target_end()"""
        val global = callAt("function is_plat(custom) end\n$hook")
        assertEquals(listOf("plat: string"), global.items)
        assertNull(callAt("local function is_plat(custom) end\n$hook").owner)

        clearApiCatalog()
        assertEquals(listOf("plat: string"), callAt(hook).items)
        assertNull(callAt(hook.replace("is_plat", "set_kind")).owner)
    }

    fun testOptionApiAtTheDescriptionRootShowsNoHint() {
        assertNull(callAt("""set_showmenu(<caret>true)""").owner)
    }

    fun testAStringInALaterArgumentDoesNotNameTheInstanceProperty() {
        val call = callAt(
            """
            target("demo")
                on_load(function (target)
                    local key = "kind"
                    target:set(key, <caret>"kind")
                end)
            target_end()
            """.trimIndent(),
        )
        assertNull(call.owner)
    }

    fun testCaretOnANestedCallNameBelongsToThatCall() {
        // The outer list holds the caret, but the caret is on another call's
        // name: that call's parameters are the ones to list.
        publishRuntimeApiTypes("target.kind_of" to "values")

        assertEquals(listOf("value..."), callAt("""target("demo") set_toolset("cc", kind_<caret>of("gcc")) target_end()""").items)
    }

    fun testIndexCallDoesNotSupplyParametersToTheIndexedValue() {
        val inner = callAt("""target("demo") handlers[set_kind(<caret>"binary")]("outer") target_end()""")
        assertEquals(listOf("kind: string"), inner.items)
        val outer = callAt("""target("demo") handlers[set_kind("binary")](<caret>"outer") target_end()""")
        assertNull(outer.owner)
    }

    fun testPropertyHintEndsWhenTheCaretEntersTheNextInvocation() {
        publishRuntimeApiTypes("target.set_kind" to "values")
        val property = callAt(
            """
            target("demo")
                on_load(function (target)
                    target:set("kind", <caret>"static")("other")
                end)
            target_end()
            """.trimIndent(),
        )
        assertEquals(listOf("name", "kind: string"), property.items)
        myFixture.editor.caretModel.moveToOffset(myFixture.file.text.indexOf("\"other\""))
        assertTrue(property.update().removed)
        val create = RecordingContext(myFixture.editor, myFixture.file)
        assertNull(handler.findElementForParameterInfo(create))
    }

    fun testCaretOutsideTheArgumentListHasNoCallToUpdate() {
        configureXMakeLua("""target("demo") set_toolset("cc", "gcc")<caret> target_end()""")

        val update = MockUpdateParameterInfoContext(myFixture.editor, myFixture.file)
        assertNull(handler.findElementForUpdatingParameterInfo(update))
    }

    fun testCaretOnTheLineBreakAfterAnUnterminatedArgumentStaysInTheCall() {
        val call = callAt(
            """
            target("demo")
                set_toolset("cc", "gc<caret>
            target_end()
            """.trimIndent()
        )

        assertEquals(listOf("toolname: string", "tool: string"), call.items)
        val update = call.update()
        assertFalse(update.removed)
        assertEquals(1, update.currentParameter)
    }

    fun testCaretOnTheLineBreakAfterTheCommaOfAnUnclosedListStaysInTheCall() {
        val call = callAt(
            """
            target("demo")
                set_toolset("cc", <caret>
            target_end()
            """.trimIndent()
        )

        val update = call.update()
        assertFalse(update.removed)
        assertEquals(1, update.currentParameter)
    }

    fun testUnclosedInstanceArgumentInsideTheCallbackShowsItsPropertyParameters() {
        // Until the argument is closed, the parser hangs the call on the call
        // that opens the callback; the hint must still be the property's.
        val call = callAt(
            """
            target("demo")
                on_load(function (target)
                    target:set("kind", "st<caret>
            target_end()
            """.trimIndent()
        )

        assertEquals(listOf("name", "kind: string"), call.items)
        val update = call.update()
        assertFalse(update.removed)
        assertEquals(1, update.currentParameter)

        handler.showParameterInfo(requireNotNull(call.owner), call.create)
        val anchor = requireNotNull(call.create.hintOffset)
        assertEquals("set(", myFixture.file.text.substring(anchor - "set".length, anchor + 1))
    }

    fun testCaretOnTheCallNameKeepsTheHint() {
        val call = callAt("""target("demo") set_too<caret>lset("cc", "gcc") target_end()""")

        assertEquals(listOf("toolname: string", "tool: string"), call.items)
        val update = call.update()
        assertFalse(update.removed)
        assertEquals(0, update.currentParameter)
    }

    fun testCaretOnTheLineAfterTheCallHasNoCallToUpdate() {
        configureXMakeLua(
            """
            target("demo")
                set_toolset("cc", "gcc")
            <caret>
            """.trimIndent()
        )

        val update = MockUpdateParameterInfoContext(myFixture.editor, myFixture.file)
        assertNull(handler.findElementForUpdatingParameterInfo(update))
    }

    fun testHintIsAnchoredAtTheOpeningParenthesis() {
        // A real controller builds the hint's range marker from this offset
        // and rejects a negative one with an IDE error.
        val call = callAt("""target("demo") set_toolset("cc", <caret>"gcc") target_end()""")

        handler.showParameterInfo(requireNotNull(call.owner), call.create)

        val anchor = requireNotNull(call.create.hintOffset)
        assertEquals('(', myFixture.file.text[anchor])
        assertEquals("set_toolset(", myFixture.file.text.substring(anchor - "set_toolset".length, anchor + 1))
    }

    private fun callAt(code: String): CallView {
        val file = configureXMakeLua(code)
        val create = RecordingContext(myFixture.editor, file)
        val owner = handler.findElementForParameterInfo(create)
        return CallView(owner, create.itemsToShow?.map { it as String }.orEmpty(), create)
    }

    private class CallView(
        val owner: LuaFunctionCall?,
        val items: List<String>,
        val create: RecordingContext,
    ) {
        /** What the platform's caret update does to the hint where the caret is. */
        fun update(): UpdateView {
            val update = RecordingUpdateContext(create.editor, create.file, create.itemsToShow)
            XMakeParameterInfoHandler().updateParameterInfo(requireNotNull(owner), update)
            return UpdateView(removed = update.hintRemoved, currentParameter = update.getCurrentParameter())
        }
    }

    private data class UpdateView(
        val removed: Boolean,
        val currentParameter: Int,
    )

    /** The platform mock records nothing; this one keeps the hint anchor. */
    private class RecordingContext(editor: Editor, file: PsiFile) : MockCreateParameterInfoContext(editor, file) {
        var hintOffset: Int? = null

        override fun showHint(element: PsiElement, offset: Int, handler: ParameterInfoHandler<*, *>) {
            hintOffset = offset
        }
    }

    /** The platform mock ignores removeHint; this one records it. */
    private class RecordingUpdateContext(editor: Editor, file: PsiFile, items: Array<Any?>?) :
        MockUpdateParameterInfoContext(editor, file, items) {
        var hintRemoved = false

        override fun removeHint() {
            hintRemoved = true
        }
    }
}
