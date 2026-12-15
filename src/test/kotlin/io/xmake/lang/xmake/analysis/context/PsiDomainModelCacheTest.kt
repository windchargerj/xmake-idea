package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.catalog.api.DomainKind

class PsiDomainModelCacheTest : XMakeTestCase() {

    fun testCachedModelInvalidatesAfterPsiModification() {
        val file = configureXMakeLua(
            """
            target("first")
                set_ki<caret>nd("binary")
            target_end()
            """.trimIndent(),
        )
        val before = PsiDomainContextQuery.stateAt(file, myFixture.caretOffset)
        assertEquals(DomainKind.CONFIGURATION, before.domain)

        WriteCommandAction.runWriteCommandAction(project) {
            val document = file.viewProvider.document
            document.insertString(
                document.textLength,
                "\ntarget(\"second\")\n    set_kind(\"binary\")\ntarget_end()\n",
            )
        }
        PsiDocumentManager.getInstance(project).commitAllDocuments()

        val after = PsiDomainContextQuery.stateAt(file, myFixture.caretOffset)
        assertEquals(DomainKind.CONFIGURATION, after.domain)
        val regions = PsiDomainContextQuery.regions(file)
        assertEquals(2, regions.count { it.domain == DomainKind.CONFIGURATION })
    }
}
