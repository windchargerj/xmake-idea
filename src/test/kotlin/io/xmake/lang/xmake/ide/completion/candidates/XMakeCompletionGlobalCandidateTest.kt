package io.xmake.lang.xmake.ide.completion.candidates

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.ide.completion.CompletionLookupContextResolver
import io.xmake.lang.xmake.language.XMakeFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class XMakeCompletionGlobalCandidateTest : XMakeTestCase() {

    fun testACrossFileDescriptionGlobalIsOfferedInNormalCompletion() {
        myFixture.addFileToProject("inc/xmake.lua", "function helper() return 1 end")
        val source = myFixture.addFileToProject(
            "xmake.lua",
            """
            includes("inc")
            helper()
            """.trimIndent(),
        )
        myFixture.configureFromExistingVirtualFile(source.virtualFile)
        val file = myFixture.file as XMakeFile
        val context = CompletionLookupContextResolver.inferLookupView(file, file.text.indexOf("helper"))
        val candidates = XMakeCompletionCandidateCollector.normalCompletions(
            project = project,
            apiContext = context,
            file = file,
            place = file.findElementAt(file.text.indexOf("helper")),
        )

        assertTrue(declarationNames(candidates).contains("helper"))
    }

    fun testACrossFileDescriptionGlobalIsNotOfferedInAScriptSandbox() {
        myFixture.addFileToProject("inc/xmake.lua", "function helper() return 1 end")
        val source = myFixture.addFileToProject(
            "xmake.lua",
            """
            includes("inc")
            target("demo")
                on_load(function()
                    <caret>
                end)
            target_end()
            """.trimIndent(),
        )
        myFixture.configureFromExistingVirtualFile(source.virtualFile)
        val file = myFixture.file as XMakeFile
        val context = CompletionLookupContextResolver.inferLookupView(file, myFixture.caretOffset)
        val candidates = XMakeCompletionCandidateCollector.normalCompletions(
            project = project,
            apiContext = context,
            file = file,
            place = file.findElementAt(myFixture.caretOffset),
        )

        assertFalse(declarationNames(candidates).contains("helper"))
    }

    private fun declarationNames(candidates: List<XMakeCompletionCandidate>): List<String> =
        candidates.mapNotNull { candidate ->
            (candidate as? XMakeCompletionCandidate.VisibleDeclaration)?.declaration?.name
        }
}
