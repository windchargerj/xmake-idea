package io.xmake.lang.lua.psi.shape

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.parseXMakeLua

class LuaCallArgumentShapesTest : XMakeTestCase() {

    fun testFirstStaticStringArgumentOnlyAcceptsStaticStringShape() {
        assertEquals(
            "demo",
            LuaCallArgumentShapes.firstStaticStringArgument(call("target(\"demo\")"))
        )
        assertNull(
            LuaCallArgumentShapes.firstStaticStringArgument(call("target(prefix .. name)"))
        )
        assertNull(
            LuaCallArgumentShapes.firstStaticStringArgument(call("target(prefix .. \"demo\")"))
        )
        assertNull(
            LuaCallArgumentShapes.firstStaticStringArgument(call("target({\"demo\"})"))
        )
        assertNull(LuaCallArgumentShapes.firstStaticStringArgument(call("target((\"demo\" .. suffix))")))
    }

    fun testFirstArgumentDisplayTextPreservesLegacyTextDisplay() {
        assertEquals(
            "demo",
            LuaCallArgumentShapes.firstArgumentDisplayText(call("target('demo')"))
        )
        assertEquals(
            "demo",
            LuaCallArgumentShapes.firstArgumentDisplayText(call("target([[demo]])"))
        )
        assertEquals(
            "prefix .. name",
            LuaCallArgumentShapes.firstArgumentDisplayText(call("target(prefix .. name)"))
        )
    }

    fun testArgumentKindPreservesEachLiteralKindAndDistinguishesMissingArguments() {
        val call = call(
            """
            target("demo", {
                kind = "binary"
            }, function()
            end, prefix .. name, -2, false, nil)
            """.trimIndent()
        )

        assertEquals(LuaLiteralKind.STRING, LuaCallArgumentShapes.argumentKind(call, 0))
        assertEquals(LuaLiteralKind.TABLE, LuaCallArgumentShapes.argumentKind(call, 1))
        assertEquals(LuaLiteralKind.FUNCTION, LuaCallArgumentShapes.argumentKind(call, 2))
        assertEquals(LuaLiteralKind.EXPRESSION, LuaCallArgumentShapes.argumentKind(call, 3))
        assertEquals(LuaLiteralKind.NUMBER, LuaCallArgumentShapes.argumentKind(call, 4))
        assertEquals(LuaLiteralKind.BOOLEAN, LuaCallArgumentShapes.argumentKind(call, 5))
        assertEquals(LuaLiteralKind.NIL, LuaCallArgumentShapes.argumentKind(call, 6))
        assertNull(LuaCallArgumentShapes.argumentKind(call, 7))
    }

    fun testNestedCallCannotSupplyItsStringToTheOuterTableOrIndex() {
        for (source in listOf("f{g('inner')}", "f({g('inner')})")) {
            val outer = call(source)
            assertEquals(source, LuaLiteralKind.TABLE, LuaCallArgumentShapes.argumentKind(outer, 0))
            assertNull(source, LuaCallArgumentShapes.firstStaticStringArgument(outer))
            assertNull(source, LuaCallArgumentShapes.argumentKind(outer, 1))
        }
        val indexed = call("f[g('inner')] 'outer'")
        assertEquals("outer", LuaCallArgumentShapes.firstStaticStringArgument(indexed))
    }

    fun testArgumentKindKeepsDirectFunctionArgumentWithNestedTableAsFunction() {
        assertEquals(
            LuaLiteralKind.FUNCTION,
            LuaCallArgumentShapes.argumentKind(call("target(function() local options = {} end)"), 0)
        )
    }

    fun testArgumentKindRejectsDynamicTableWrapperAsTableArgument() {
        assertEquals(
            LuaLiteralKind.EXPRESSION,
            LuaCallArgumentShapes.argumentKind(call("target(({ name = \"demo\" }).name)"), 0)
        )
        assertEquals(
            LuaLiteralKind.EXPRESSION,
            LuaCallArgumentShapes.argumentKind(call("target(make_specs({\"core.base.json\"}))"), 0)
        )
        assertEquals(
            LuaLiteralKind.EXPRESSION,
            LuaCallArgumentShapes.argumentKind(call("target(make_specs({ cb = function() end }))"), 0)
        )
    }

    fun testArgumentListStabilityDistinguishesCompleteAndRecoveredShapes() {
        listOf(
            "target()",
            "target( )",
            "target(\"app\")",
            "target \"app\"",
            "target { name = \"app\" }",
        ).forEach { code ->
            assertTrue(code, LuaCallArgumentShapes.hasStableArgumentList(call(code)))
        }
        listOf(
            "target(\"app\",",
            "target(\"app\", )",
            "target(",
        ).forEach { code ->
            assertFalse(code, LuaCallArgumentShapes.hasStableArgumentList(call(code)))
        }
        assertTrue(
            "target([[long name]])",
            LuaCallArgumentShapes.hasStableArgumentList(call("target([[long name]])")),
        )
    }

    fun testFunctionBodyArgumentDetectionUsesFirstFunctionBodyDescendantShape() {
        val call = call(
            """
            target("demo", function()
                local nested = function()
                end
            end)
            """.trimIndent()
        )
        val functionBodies = PsiTreeUtil.findChildrenOfType(call, LuaFunctionBody::class.java).toList()
        assertEquals(2, functionBodies.size)
        val outerFunctionBody = functionBodies[0]
        val nestedFunctionBody = functionBodies[1]

        assertTrue(LuaCallArgumentShapes.hasFunctionBodyArgument(call))
        assertTrue(LuaCallArgumentShapes.hasArgumentWhoseFirstFunctionBodyIs(call, outerFunctionBody))
        assertFalse(LuaCallArgumentShapes.hasArgumentWhoseFirstFunctionBodyIs(call, nestedFunctionBody))
    }

    private fun call(code: String): LuaFunctionCall {
        val file = parseXMakeLua(code)
        return requireNotNull(PsiTreeUtil.findChildOfType(file, LuaFunctionCall::class.java))
    }
}
