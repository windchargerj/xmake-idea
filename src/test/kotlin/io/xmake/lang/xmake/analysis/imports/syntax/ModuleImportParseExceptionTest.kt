package io.xmake.lang.xmake.analysis.imports.syntax

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall

class ModuleImportParseExceptionTest : XMakeTestCase() {

    fun testPreservesImportParseMessagePrefixAndCause() {
        val cause = IllegalArgumentException("bad literal")
        val exception = ModuleImportParseException("Invalid string literal", cause)

        assertEquals("Import parse error: Invalid string literal", exception.message)
        assertSame(cause, exception.cause)
    }

    fun testBlankModulePathFailsOnlyTheInvalidImport() {
        val file = configureXMakeLua(
            """
            import("   ")
            import("core.base.json")
            """.trimIndent()
        )
        val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).sortedBy { it.textOffset }
        val failure = PsiScriptImportCallParser.parse(calls.first()).exceptionOrNull()

        assertTrue(failure is ModuleImportParseException)
        assertEquals("Import parse error: Module path cannot be empty", failure?.message)
        assertEquals("core.base.json", PsiScriptImportCallParser.parse(calls.last()).getOrThrow().modulePath.value)
    }
}
