package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.parseXMakeLua

class LuaLiteralKindTest : XMakeTestCase() {
    fun testOnlyAWholeNumberOrItsUnaryMinusCountsAsANumericLiteral() {
        val call = call("f(1, -2.5e3, -(0x1), ((0x1.fp2)), name1, -name, 1 + 2, -1^2, -(1 + 2), t[1])")
        val arguments = call.arguments
        assertEquals(10, arguments.size)
        for (argument in arguments.take(4)) assertEquals(argument.text, LuaLiteralKind.NUMBER, argument.literalKind())
        for (argument in arguments.drop(4)) assertEquals(argument.text, LuaLiteralKind.EXPRESSION, argument.literalKind())
    }

    fun testGroupingPreservesValuesButOperationsAndCallsDoNot() {
        val call = call("f((true), false, ((nil)), (function() end), not true, 'a' .. 'b', (function() end)())")
        assertEquals(
            listOf(
                LuaLiteralKind.BOOLEAN, LuaLiteralKind.BOOLEAN, LuaLiteralKind.NIL, LuaLiteralKind.FUNCTION,
                LuaLiteralKind.EXPRESSION, LuaLiteralKind.EXPRESSION, LuaLiteralKind.EXPRESSION,
            ),
            call.arguments.map { it.literalKind() },
        )
        assertEquals(LuaLiteralKind.FUNCTION, LuaCallArgumentShapes.argumentKind(call, 3))
    }

    fun testAStringCanBeCompleteWithoutHavingAnExactUnescapedValue() {
        val quoted = call("f('a\\nb')").arguments.single()
        assertEquals(LuaLiteralKind.STRING, quoted.literalKind())
        assertNull(LuaStaticStringLiterals.exactUnescapedStaticContentText(quoted))
        for (source in listOf("f 'text'", "f((('text')))", "f(([=[\ntext]=]))")) {
            val call = call(source)
            assertEquals(source, LuaLiteralKind.STRING, call.arguments.single().literalKind())
            assertEquals(source, LuaLiteralKind.STRING, LuaCallArgumentShapes.argumentKind(call, 0))
            assertEquals(source, "text", LuaCallArgumentShapes.firstStaticStringArgument(call))
            assertEquals(source, "text", LuaCallArgumentShapes.firstArgumentDisplayText(call))
        }
        for (source in listOf("f(\"text", "f('text", "f([=[text")) {
            val incomplete = call(source, complete = false)
            assertEquals(source, LuaLiteralKind.INCOMPLETE, LuaCallArgumentShapes.argumentKind(incomplete, 0))
            assertNull(source, LuaCallArgumentShapes.firstStaticStringArgument(incomplete))
        }
    }

    fun testTableArgumentsAlwaysExposeTheSameDirectConstructor() {
        for (source in listOf("f{nested={x=1}; 2}", "f((({nested={x=1}; 2})))")) {
            val call = call(source)
            val argument = call.arguments.single()
            assertEquals(source, LuaLiteralKind.TABLE, argument.literalKind())
            assertEquals(source, LuaLiteralKind.TABLE, LuaCallArgumentShapes.argumentKind(call, 0))
            val table = requireNotNull(LuaStaticTableConstructors.table(argument))
            assertEquals(listOf("nested={x=1}", "2"), table.directFields().map { it.text })
        }
        val access = call("f(({nested={}}).nested)")
        assertEquals(LuaLiteralKind.EXPRESSION, access.arguments.single().literalKind())
        assertEquals(LuaLiteralKind.EXPRESSION, LuaCallArgumentShapes.argumentKind(access, 0))
        assertNull(LuaStaticTableConstructors.table(access.arguments.single()))
    }

    private fun call(source: String, complete: Boolean = true): LuaFunctionCall {
        val file = parseXMakeLua(source)
        if (complete) assertNull(source, PsiTreeUtil.findChildOfType(file, PsiErrorElement::class.java))
        return requireNotNull(PsiTreeUtil.findChildOfType(file, LuaFunctionCall::class.java))
    }
}
