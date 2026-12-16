package io.xmake.lang.lua.psi

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase

/** The node classes the parser builds for the constructs of the language. */
class LuaPsiTreeTest : XMakeTestCase() {

    fun testIdentifierNamesTheCalledFunction() {
        val file = configureXMakeLua("target(\"app\")")
        val identifier = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).single()
        val call = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single()

        assertEquals("target", identifier.text)
        assertEquals("target", identifier.name)
        assertSame(identifier, call.calledFunction)
    }

    fun testParserCreatesDefinitionNodes() {
        val file = configureXMakeLua(
            """
            local first, second = 1, 2
            local values = { name = "app" }
            local callback = function(input) return input end
            function values.run(input)
                first, second = second, first
                return input
            end
            """.trimIndent()
        )

        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaAttributeNameList::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaFieldList::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaFunctionDefinition::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaFunctionName::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaParameterList::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaReturnStatement::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaStatement::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaVariableDefinition::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaVariableList::class.java).isNotEmpty())
    }

    fun testParserCreatesScopeNodes() {
        val file = configureXMakeLua(
            """
            local callback = function(input)
                return input
            end
            """.trimIndent()
        )

        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaChunk::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaBlock::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaFunctionBody::class.java).isNotEmpty())
    }

    fun testParserCreatesExpressionNodes() {
        val file = configureXMakeLua(
            """
            local value = { name = "app" }
            target(value)
            """.trimIndent()
        )

        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaExpression::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaExpressionList::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaString::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaTableConstructor::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaArgs::class.java).isNotEmpty())
        assertTrue(PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).isNotEmpty())
    }
}
