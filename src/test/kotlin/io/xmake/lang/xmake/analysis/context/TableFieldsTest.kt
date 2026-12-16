package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class TableFieldsTest : XMakeTestCase() {
    fun testAKeyedFieldIsReadAsOneKeyEqualsValueShape() {
        val file = configureXMakeLua(
            """
            target("demo", {
                on_load = function(target)
                end,
                value = 1,
                "positional",
            })
            """.trimIndent()
        )
        val body = PsiTreeUtil.findChildOfType(file, LuaFunctionBody::class.java)
        val fields = TableFields.around(requireNotNull(body))
        val field = requireNotNull(fields).holding(requireNotNull(body))

        requireNotNull(field)
        assertTrue(fields.directFunctionValue(field) === body)
        assertEquals("on_load", fields.keyOf(field).name)
        assertEquals(listOf("on_load", "value"), fields.keyedFields.map(fields::keyOf).map { it.name })
    }
}
