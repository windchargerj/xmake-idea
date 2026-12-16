package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase

class LuaFunctionDeclarationScannerTest : XMakeTestCase() {

    fun testDeclarationAnchorsComeFromTheHeaderEvenWhenTheBodyDeclaresTheSameName() {
        for (header in listOf("local function build()", "build = function()")) {
            val source = "$header function build() end end"
            val (outer, inner) = declarations(source)
            assertEquals(source.indexOf("build"), outer.declarationElement.textOffset)
            assertEquals(source.lastIndexOf("build"), inner.declarationElement.textOffset)
            assertTrue(outer.isTopLevelScope)
            assertFalse(inner.isTopLevelScope)
        }
    }

    fun testEarlierChunkLocalsPreventBothFormsOfFunctionWriteFromBeingExported() {
        val declarations = declarations(
            """
            local a, b
            a = function() end
            function b() end
            local function c() end
            c = function() end
            function public() end
            local public
            public = function() end
            do local other end
            other = function() end
            """.trimIndent(),
        )
        assertEquals(listOf("a", "b", "c", "c", "public"), declarations.filter { it.isLocalFunction }.map { it.name })
        assertEquals(listOf("public", "other"), declarations.filterNot { it.isLocalFunction }.map { it.name })
    }

    fun testOnlyAnAssignedFunctionValueContributesADeclaration() {
        val declarations = declarations(
            """
            wrapped = wrap(function() end)
            indirect = function() end and replacement
            direct = function() end
            function api:run() end
            """.trimIndent(),
        )
        assertEquals(listOf(listOf("direct"), listOf("api", "run")), declarations.map { it.path })
    }

    private fun declarations(source: String): List<LuaFunctionDeclaration> {
        val file = configureXMakeLua(source)
        assertNull(source, PsiTreeUtil.findChildOfType(file, PsiErrorElement::class.java))
        return requireNotNull(LuaFunctionDeclarationScanner.scan(file)).declarations
    }
}
