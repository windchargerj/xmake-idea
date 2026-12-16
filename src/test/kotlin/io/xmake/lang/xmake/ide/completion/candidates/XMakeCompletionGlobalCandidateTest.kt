package io.xmake.lang.xmake.ide.completion.candidates

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.language.XMakeFile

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
        val context = LookupContext.at(file, file.text.indexOf("helper"))
        val candidates = XMakeIdentifierCompletionSource.identifierCompletions(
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
        val context = LookupContext.at(file, myFixture.caretOffset)
        val candidates = XMakeIdentifierCompletionSource.identifierCompletions(
            project = project,
            apiContext = context,
            file = file,
            place = file.findElementAt(myFixture.caretOffset),
        )

        assertFalse(declarationNames(candidates).contains("helper"))
    }

    fun testLocalShadowingIncludedFunctionIsShownAsLocal() {
        helperCompletion(shadowed = true).completion {
            item("helper").typeTextIs("local")
        }
    }

    fun testLocalShadowingIncludedFunctionInsertsWithoutParentheses() {
        helperCompletion(shadowed = true).completionInsertion(select = "helper") {
            documentEndsWith("local result = helper")
        }
    }

    fun testIncludedFunctionIsNotShownAsLocalFunction() {
        helperCompletion(shadowed = false).completion {
            item("helper").typeTextIs("global function")
        }
    }

    fun testIncludedVariableIsNotShownAsLocal() {
        helperCompletion(shadowed = false, declaration = "helper = 42").completion {
            item("helper").typeTextIs("global")
        }
    }

    fun testIncludedFunctionInsertsWithParentheses() {
        helperCompletion(shadowed = false).completionInsertion(select = "helper") {
            documentEndsWith("local result = helper()")
        }
    }

    fun testLaterIncludePresentsItsFunctionOverAnEarlierAssignment() {
        competingWrites(includeLast = true).completion {
            item("helper").typeTextIs("global function")
        }
    }

    fun testLaterIncludeInsertsTheFunctionCall() {
        competingWrites(includeLast = true).completionInsertion(select = "helper") {
            documentEndsWith("local result = helper()")
        }
    }

    fun testLaterAssignmentPresentsAVariableOverAnIncludedFunction() {
        competingWrites(includeLast = false).completion {
            item("helper").typeTextIs("global")
        }
    }

    fun testLaterAssignmentInsertsOnlyTheName() {
        competingWrites(includeLast = false).completionInsertion(select = "helper") {
            documentEndsWith("local result = helper")
        }
    }

    private fun competingWrites(includeLast: Boolean) = code {
        file("project/inc/xmake.lua", "function helper() end")
        val include = """includes("inc")"""
        val assignment = "helper = 42"
        script(
            "project/xmake.lua",
            """
            ${if (includeLast) assignment else include}
            ${if (includeLast) include else assignment}
            local help_text = ""
            local result = hel<caret>
            """,
        )
    }

    private fun helperCompletion(shadowed: Boolean, declaration: String = "function helper() end") = code {
        file("project/inc/xmake.lua", declaration)
        // A second prefix match keeps the lookup open for presentation checks.
        script(
            "project/xmake.lua",
            """
            includes("inc")
            local help_text = ""
            ${if (shadowed) "local helper = 42" else ""}
            local result = hel<caret>
            """,
        )
    }

    private fun declarationNames(candidates: List<XMakeCompletionCandidate>): List<String> =
        candidates.mapNotNull { candidate ->
            (candidate as? XMakeCompletionCandidate.VisibleDeclaration)?.declaration?.name
        }
}
