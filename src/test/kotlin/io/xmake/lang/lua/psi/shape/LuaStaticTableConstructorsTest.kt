package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.parseXMakeLua

class LuaStaticTableConstructorsTest : XMakeTestCase() {

    fun testOnlyNumericIndexOneDeterminesTheFirstSlot() {
        fun shape(fields: String): LuaFirstIndexShape {
            val table = requireNotNull(LuaStaticTableConstructors.table(firstArgument("target({$fields})")))
            return LuaStaticTableConstructors.firstIndexShape(table)
        }
        assertEquals(LuaFirstIndexShape.NIL, shape("[-1] = true, ['1'] = true, [true] = 1"))
        assertEquals(LuaFirstIndexShape.NON_NIL, shape("[(0x1)] = false"))
        assertEquals(LuaFirstIndexShape.NON_NIL, shape("[1.0] = -3"))
        assertEquals(LuaFirstIndexShape.UNKNOWN, shape("[1 + 0] = true"))
        assertEquals(LuaFirstIndexShape.UNKNOWN, shape("[1] = nil, false"))
    }

    fun testTableAcceptsDirectAndExpressionWrappedLuaTables() {
        assertEquals(
            "{\"core.base.json\"}",
            LuaStaticTableConstructors.table(firstArgument("target({\"core.base.json\"})"))?.text
        )
        assertEquals(
            "{alias = \"json\"}",
            LuaStaticTableConstructors.table(call("target(\"demo\", {alias = \"json\"})").arguments[1])?.text
        )
    }

    fun testPositionalStringExpressionsExposePsiStringsWithoutRawNodeWalking() {
        val table = requireNotNull(
            LuaStaticTableConstructors.table(firstArgument("target({\"core\", \"demo\"})")),
        )

        val expressions = requireNotNull(LuaStaticTableConstructors.positionalStringExpressions(table))
        assertEquals(listOf("\"core\"", "\"demo\""), expressions.map { it.text })
        assertEquals(listOf("core", "demo"), LuaStaticTableConstructors.positionalStrings(table))
    }

    fun testTableRejectsDynamicAndNestedTableShapes() {
        assertNull(LuaStaticTableConstructors.table(firstArgument("target(make_specs({\"core.base.json\"}))")))
        assertNull(LuaStaticTableConstructors.table(firstArgument("target(({\"core.base.json\"}).options)")))
        assertNull(LuaStaticTableConstructors.table(firstArgument("target(name)")))
        assertNull(LuaStaticTableConstructors.table(firstArgument("target(\"core.base.json\")")))
    }

    private fun firstArgument(code: String): PsiElement =
        call(code).arguments.first()

    private fun call(code: String, calleeName: String = "target"): LuaFunctionCall {
        val file = parseXMakeLua(code)
        return PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            .first { it.calleeName == calleeName }
    }
}
