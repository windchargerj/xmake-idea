package io.xmake.lang.lua.analysis

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase

class LuaWritesTest : XMakeTestCase() {

    fun testDeclarationAnchorsComeFromTheHeaderEvenWhenTheBodyDeclaresTheSameName() {
        for (header in listOf("local function build()", "build = function()")) {
            val source = "$header function build() end end"
            val (outer, inner) = writes(source).all.filter { it.body != null }.toList()
            assertEquals(source.indexOf("build"), outer.declarationElement.textOffset)
            assertEquals(source.lastIndexOf("build"), inner.declarationElement.textOffset)
            assertTrue(outer.isTopLevelScope)
            assertFalse(inner.isTopLevelScope)
        }
    }

    fun testEarlierChunkLocalsPreventBothFormsOfFunctionWriteFromBeingExported() {
        val source = """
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
        """.trimIndent()
        val writes = writes(source)
        val globals = writes.topLevelGlobals
        assertEquals(listOf("public", "other"), globals.map { it.name })
        val global = globals.single { it.name == "public" }
        assertEquals(source.indexOf("public"), global.declarationElement.textOffset)

        val locals = writes.all.filter { it.body != null && it.rootBinding != null }.toList()
        assertEquals(listOf("a", "b", "c", "c", "public"), locals.map { it.name })
        val local = locals.single { it.name == "public" }
        assertEquals(source.lastIndexOf("public"), local.declarationElement.textOffset)
        assertEquals(source.indexOf("local public") + "local ".length, local.rootBinding?.textOffset)
    }

    fun testOnlyAnAssignedFunctionValueContributesADeclaration() {
        val writes = writes(
            """
            wrapped = wrap(function() end)
            indirect = function() end and replacement
            direct = function() end
            function api:run() end
            """.trimIndent(),
        )
        val paths = writes.all.filter { it.body != null }.map { it.path.joinToString(".") { name -> name.name } }
        assertEquals(listOf("direct", "api.run"), paths.toList())
    }

    fun testEnvironmentAndLocalReadsObserveEditsToTheSameFile() {
        val file = configureXMakeLua("local f\nf = function() end\nf()")
        val initial = LuaWrites.forFile(file)
        val assignment = initial.assignmentsTo("f").single()
        assertNotNull(assignment.rootBinding)
        assertTrue(LuaNameVisibility.environmentWrites(assignment.statement).isEmpty())
        assertTrue(initial.topLevelGlobals.isEmpty())

        val document = myFixture.editor.document
        WriteCommandAction.runWriteCommandAction(project) { document.deleteString(0, "local f\n".length) }
        PsiDocumentManager.getInstance(project).commitDocument(document)
        val global = LuaWrites.forFile(file).topLevelGlobals.single()
        assertEquals(0, global.declarationElement.textOffset)
        assertNull(global.rootBinding)
        assertSame(global.declarationElement, LuaNameVisibility.environmentWrites(global.statement).single())
    }

    fun testARepeatedBlockHasFreshLocalsButCanSeeEarlierWritesToOuterBindings() = code {
        """
        local outer = first
        while running do
            local inner = first
            use(outer, inner)
            outer, inner = second, second
        end
        """
    }.editor {
        val (outer, outerUse) = identifiers("outer")
        val (inner, innerUse) = identifiers("inner")
        assertNull(LuaLocalAssignments.valueSource(outer, outerUse, outerUse.textOffset))
        assertSame(inner, LuaLocalAssignments.valueSource(inner, innerUse, innerUse.textOffset))
    }

    private fun writes(source: String): LuaWrites {
        val file = configureXMakeLua(source)
        assertNull(source, PsiTreeUtil.findChildOfType(file, PsiErrorElement::class.java))
        return LuaWrites.forFile(file)
    }
}
