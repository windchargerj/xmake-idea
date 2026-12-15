package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.TextRange
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier

class PsiScriptContextRegionTest : XMakeTestCase() {

    fun testPointerBackedRegionKeepsItsRangeAndResolvesItsElement() {
        val file = configureXMakeLua("target(\"demo\")")
        val ranged = PsiScriptContextRegion.from(TextRange(1, 4), file)
        val collapsed = PsiScriptContextRegion.from(TextRange(2, 2), file)

        assertEquals(TextRange(1, 4), ranged.range)
        assertEquals(TextRange(2, 2), collapsed.range)
        assertSame(
            file,
            ReadAction.computeBlocking<Any?, RuntimeException> { ranged.resolve() },
        )
    }

    fun testPointerResolutionTracksPsiInvalidation() {
        val file = configureXMakeLua("local remove_me = true")
        val identifier = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .single { it.text == "remove_me" }
        val region = PsiScriptContextRegion.from(identifier.textRange, identifier)

        WriteCommandAction.runWriteCommandAction(project) {
            identifier.delete()
        }

        ReadAction.computeBlocking<Unit, RuntimeException> {
            assertNull(region.resolve())
        }
    }
}
