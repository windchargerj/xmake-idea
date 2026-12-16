package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

class PsiDomainModelCacheTest : XMakeTestCase() {

    fun testAppendingAnOptionKeepsTheFirstTargetAndScopesTheNewCall() {
        val file = configureXMakeLua(
            """
            target("first")
                set_ki<caret>nd("binary")
            target_end()
            """.trimIndent(),
        )
        val firstCall = myFixture.caretOffset
        val before = file.domainStateAt(firstCall)
        assertEquals(ConfigurationScopeKind.TARGET, before.primaryScope.configurationScopeKind)

        WriteCommandAction.runWriteCommandAction(project) {
            val document = file.viewProvider.document
            document.insertString(
                document.textLength,
                "\noption(\"second\")\n    set_default(true)\noption_end()\n",
            )
        }
        PsiDocumentManager.getInstance(project).commitAllDocuments()

        val first = file.domainStateAt(firstCall).primaryScope
        val second = file.domainStateAt(file.text.indexOf("set_default")).primaryScope
        assertEquals(ConfigurationScopeKind.TARGET, first.configurationScopeKind)
        assertEquals(ConfigurationScopeKind.OPTION, second.configurationScopeKind)
        assertEquals(DomainKind.DESCRIPTION, file.domainStateAt(file.textLength).primaryScope.domain)
    }
}
