package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier

class LuaNamedFunctionTest : XMakeTestCase() {

    fun testEachFunctionKeepsItsOwnNameEvenWhenAnInnerDeclarationRepeatsIt() {
        val source = "local function build() function build() end end"
        val (outer, inner) = bodies(source)
        val local = requireNotNull(outer.definition())
        val write = requireNotNull(inner.definition())
        assertSame(outer, local.body)
        assertSame(inner, write.body)
        assertEquals(source, local.statement.text)
        assertEquals("function build() end", write.statement.text)
        assertEquals(source.indexOf("build"), local.bareName?.textOffset)
        assertEquals(source.lastIndexOf("build"), write.bareName?.textOffset)
        assertTrue(local.declaresLocal)
        assertFalse(write.declaresLocal)
    }

    fun testMemberDeclarationsKeepTheWholePathWithoutBindingABareName() {
        val (field, method) = bodies("function net.io.open() end\nfunction client:run() end")
        for ((body, expected) in listOf(field to listOf("net", "io", "open"), method to listOf("client", "run"))) {
            val definition = requireNotNull(body.definition())
            assertEquals(expected, definition.path.map { it.name })
            assertNull(definition.bareName)
        }
    }

    fun testInitializersMatchTheirSlotsWithoutCountingAttributeNamesOrDroppingMemberTargets() {
        val functions = bodies(
            """
            local first <const>, second = function() end, (function() end)
            object.field, third, object[i], fourth = function() end, function() end, 0, function() end
            fifth = function() end, function() end
            """.trimIndent(),
        )
        assertEquals(
            listOf("first", "second", null, "third", "fourth", "fifth", null),
            functions.map { it.definition()?.bareName?.name },
        )
        assertEquals(listOf("object", "field"), functions[2].definition()?.path?.map { it.name })
        for (body in functions) {
            val name = body.definition()?.bareName ?: continue
            val value = requireNotNull(LuaAssignmentInitializerShapes.initializerExpression(name))
            assertTrue(name.name, PsiTreeUtil.isAncestor(value, body, true))
        }
    }

    fun testAssignmentNamesTheWriteAndLeavesTheEarlierLocalDeclarationAlone() {
        val body = bodies("local f\nf = function() end").single()
        val names = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java).sortedBy { it.textOffset }
        val definition = requireNotNull(body.definition())
        assertSame(names.last(), definition.bareName)
        assertFalse(definition.declaresLocal)
    }

    fun testOnlyTheWholeFunctionValueBelongsToTheAssignment() {
        val functions = bodies(
            """
            local wrapped = wrap(function() end)
            local table = { key = function() end }
            chained = (function() end)()
            choice = function() end and replacement
            local outer = function() return function() end end
            """.trimIndent(),
        )
        assertEquals(listOf(null, null, null, null, "outer", null), functions.map { it.definition()?.bareName?.name })
        assertEquals(1, functions.count { it.definition() != null })
    }

    private fun bodies(source: String): List<LuaFunctionBody> {
        val file = configureXMakeLua(source)
        assertNull(source, PsiTreeUtil.findChildOfType(file, PsiErrorElement::class.java))
        return PsiTreeUtil.findChildrenOfType(file, LuaFunctionBody::class.java).sortedBy { it.textOffset }
    }
}
