package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.parseXMakeLua

class LuaDirectExpressionShapesTest : XMakeTestCase() {

    fun testFunctionCallAcceptsDirectAndExpressionWrappedCallsOnlyWhenVisibleRangeMatches() {
        val directCall = firstCall("target(\"demo\")")
        assertSame(directCall, LuaDirectExpressionShapes.functionCall(directCall))

        val wrappedCallExpression = firstArgument("target(makeName())")
        assertEquals("makeName()", LuaDirectExpressionShapes.functionCall(wrappedCallExpression)?.text)

        val mixedExpression = firstArgument("target(makeName() .. suffix)")
        assertNull(LuaDirectExpressionShapes.functionCall(mixedExpression))
    }

    fun testIdentifierExpressionAcceptsOnlyDirectIdentifierShape() {
        assertEquals(
            "path",
            LuaDirectExpressionShapes.identifierExpression(firstArgument("target(path)"))?.text
        )
        assertNull(LuaDirectExpressionShapes.identifierExpression(firstArgument("target(path.join)")))
        assertNull(LuaDirectExpressionShapes.identifierExpression(firstArgument("target(makeName())")))
        assertNull(LuaDirectExpressionShapes.identifierExpression(firstArgument("target(prefix .. name)")))
    }

    fun testFunctionCallTargetUsesInnermostDirectCallIdentifier() {
        val call = firstCall("path.join(\"src\")")

        assertEquals("join", LuaDirectExpressionShapes.functionCallTarget(call)?.text)
        assertEquals("join", LuaDirectExpressionShapes.functionCallTarget(firstCall("path.join(name)"))?.text)
    }

    private fun firstCall(code: String): LuaFunctionCall {
        val file = parseXMakeLua(code)
        return requireNotNull(PsiTreeUtil.findChildOfType(file, LuaFunctionCall::class.java))
    }

    private fun firstArgument(code: String): PsiElement {
        val call = firstCall(code)
        return call.arguments.first()
    }
}
