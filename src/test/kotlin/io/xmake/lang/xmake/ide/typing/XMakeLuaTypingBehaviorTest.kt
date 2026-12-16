package io.xmake.lang.xmake.ide.typing

import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.CodeInsightSettings
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.util.Condition
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import java.util.concurrent.TimeUnit

class XMakeLuaTypingBehaviorTest : XMakeTestCase() {

    private var originalPairBracket = false
    private var originalPairQuote = false
    private val handler = XMakeLuaTypedHandler()
    private var autoPopupRequests = 0

    override fun setUp() {
        super.setUp()
        val settings = CodeInsightSettings.getInstance()
        originalPairBracket = settings.AUTOINSERT_PAIR_BRACKET
        originalPairQuote = settings.AUTOINSERT_PAIR_QUOTE
        settings.AUTOINSERT_PAIR_BRACKET = true
        settings.AUTOINSERT_PAIR_QUOTE = true
        project.registerOrReplaceServiceInstance(
            AutoPopupController::class.java,
            object : AutoPopupController() {
                override fun scheduleAutoPopup(
                    editor: Editor,
                    type: CompletionType,
                    condition: Condition<in PsiFile>?
                ) {
                    autoPopupRequests++
                }

                @Deprecated("Deprecated in Java", ReplaceWith("scheduleAutoPopup(editor, condition)"))
                override fun autoPopupMemberLookup(editor: Editor, condition: Condition<in PsiFile>?) = Unit

                @Suppress("removal")
                @Deprecated("Deprecated in Java", ReplaceWith("scheduleAutoPopup(editor, type, condition)"))
                override fun autoPopupMemberLookup(
                    editor: Editor,
                    type: CompletionType,
                    condition: Condition<in PsiFile>?
                ) = Unit

                override fun autoPopupParameterInfo(editor: Editor, context: PsiElement?) = Unit

                override fun cancelAllRequests() = Unit

                override fun waitForDelayedActions(timeout: Long, unit: TimeUnit) = Unit
            },
            testRootDisposable
        )
    }

    override fun tearDown() {
        try {
            val settings = CodeInsightSettings.getInstance()
            settings.AUTOINSERT_PAIR_BRACKET = originalPairBracket
            settings.AUTOINSERT_PAIR_QUOTE = originalPairQuote
        } finally {
            super.tearDown()
        }
    }

    fun testTypingOpenParenInsertsClosingParen() {
        code { "print(<caret>" }.editor {
            val result = typeWithHandler('(')

            assertEquals(TypedHandlerDelegate.Result.STOP, result)
            view()
                .documentIs("print()", trimActual = false)
                .caretAt("print(".length)
        }
    }

    fun testTypingDoubleQuoteInsertsClosingQuote() {
        code { "target(\"<caret>)" }.editor {
            val result = typeWithHandler('"')

            assertEquals(TypedHandlerDelegate.Result.STOP, result)
            view()
                .documentIs("target(\"\")", trimActual = false)
                .caretAt("target(\"".length)
        }
    }

    fun testTypingClosingParenSkipsExistingClosingParen() {
        code { "print(<caret>)" }.editor {
            assertEquals(
                TypedHandlerDelegate.Result.STOP,
                handler.beforeCharTyped(')', project, editor, file, file.fileType)
            )
            view()
                .documentIs("print()", trimActual = false)
                .caretAt("print()".length)
        }
    }

    fun testTypingACallPairsAndSkipsBothDelimitersInTheEditor() {
        code { "target<caret>" }.editor {
            myFixture.type('(')
            myFixture.checkResult("target(<caret>)")
            myFixture.type('"')
            myFixture.checkResult("""target("<caret>")""")
            myFixture.type("demo")
            myFixture.type('"')
            myFixture.checkResult("""target("demo"<caret>)""")
            myFixture.type(')')
            myFixture.checkResult("""target("demo")<caret>""")
        }
    }

    fun testRealTypingOpenParenInOnBuildAddsSingleClosingParen() {
        code {
            """
            target("abc")
                on_build<caret>
            target_end()
            """
        }.typing('(') {
            documentIs(
                """
                target("abc")
                    on_build()
                target_end()
                """
            )
        }
    }

    fun testRealTypingQuoteInAddFilesAddsClosingQuote() {
        code {
            """
            target("abc")
                add_files(<caret>)
            target_end()
            """
        }.typing('"') {
            documentIs(
                """
                target("abc")
                    add_files("")
                target_end()
                """
            )
        }
    }

    fun testRealTypingQuoteInsideOrdinaryStringDoesNotInsertPair() {
        code {
            """set_values("message", "hello <caret>world")"""
        }.typing('\'') {
            documentIs("""set_values("message", "hello 'world")""", trimActual = false)
        }
    }

    fun testEnterAfterForDoIndentsLoopBody() {
        code {
            """
            target("demo")
                for _, name in ipairs({"pthread", "dl"}) do<caret>
            target_end()
            """
        }.typing('\n') {
            documentIs(
                """
                target("demo")
                    for _, name in ipairs({"pthread", "dl"}) do
                        ${""}
                target_end()
                """,
                trimActual = false
            )
            caretAfterFirst("        ")
        }
    }

    fun testEnterBetweenForDoAndEndIndentsLoopBody() {
        code {
            """
            target("demo")
                for _, name in ipairs({"pthread", "dl"}) do <caret>end
            target_end()
            """
        }.typing('\n') {
            documentIs(
                """
                target("demo")
                    for _, name in ipairs({"pthread", "dl"}) do
                        ${""}
                    end
                target_end()
                """,
                trimActual = false
            )
            caretAfterFirst("        ")
        }
    }

    fun testEnterBetweenIfThenAndEndIndentsThenBody() {
        code {
            """if is_plat("windows") then <caret>end"""
        }.typing('\n') {
            documentIs(
                """
                if is_plat("windows") then
                    ${""}
                end
                """,
                trimActual = false
            )
            caretAfterFirst("    ")
        }
    }

    fun testEnterBetweenRepeatAndUntilIndentsRepeatBody() {
        code {
            """repeat <caret>until done"""
        }.typing('\n') {
            documentIs(
                """
                repeat
                    ${""}
                until done
                """,
                trimActual = false
            )
            caretAfterFirst("    ")
        }
    }

    fun testEnterAfterFunctionHeaderIndentsFunctionBody() {
        code {
            """
            target("demo")
                on_load(function(target)<caret>
                end)
            target_end()
            """
        }.typing('\n') {
            documentIs(
                """
                target("demo")
                    on_load(function(target)
                        ${""}
                    end)
                target_end()
                """,
                trimActual = false
            )
            caretAfterFirst("        ")
        }
    }

    fun testEnterBeforeEmptyFunctionEndIndentsFunctionBody() {
        code {
            """
            target("demo")
                on_load(function(target)<caret>end)
            target_end()
            """
        }.typing('\n') {
            documentIs(
                """
                target("demo")
                    on_load(function(target)
                        ${""}
                    end)
                target_end()
                """,
                trimActual = false
            )
            caretAfterFirst("        ")
        }
    }

    fun testEnterOnLineBeforeEmptyFunctionEndKeepsBodyIndent() {
        code {
            """
            target("demo")
                on_load(function(target)
            <caret>end)
            target_end()
            """
        }.typing('\n') {
            documentIs(
                """
                target("demo")
                    on_load(function(target)
                        ${""}
                    end)
                target_end()
                """,
                trimActual = false
            )
        }
    }

    fun testEnterBeforeCommentedFunctionEndDoesNotTreatBodyAsEmpty() {
        code {
            """
            target("demo")
                on_load(function(target)
                    -- keep
            <caret>end)
            target_end()
            """
        }.typing('\n') {
            documentIs(
                """
                target("demo")
                    on_load(function(target)
                        -- keep
                        ${""}
                    end)
                target_end()
                """,
                trimActual = false
            )
        }
    }

    fun testEnterAfterTargetUsesDomainIndent() {
        code {
            """
            target("demo")<caret>
            target_end()
            """
        }.typing('\n') {
            documentIs(
                """
                target("demo")
                    ${""}
                target_end()
                """,
                trimActual = false
            )
            caretAfterFirst("    ")
        }
    }

    /** A scope that is still open at the end of the file is a scope all the same: the line after
     *  its opening call lies in its body, as it does when the closing call is already there. */
    fun testEnterAfterAnUnclosedTargetAtTheEndOfFileUsesDomainIndent() {
        code {
            """
            target("demo")<caret>
            """
        }.typing('\n') {
            documentIsExactly("target(\"demo\")\n    ")
            caretAfterFirst("    ")
        }
    }

    fun testEnterAfterAnUnclosedOptionAtTheEndOfFileUsesDomainIndent() {
        code {
            """
            option("fast")<caret>
            """
        }.typing('\n') {
            documentIsExactly("option(\"fast\")\n    ")
            caretAfterFirst("    ")
        }
    }

    /** A call that closes its scope on its own line, `target("demo", function() end)`, leaves
     *  no body the line after it could belong to: Enter just breaks the line. */
    fun testEnterAfterASelfClosingCallBuildsNoBodyLine() {
        code {
            """
            target("demo", function() end)<caret>
            """
        }.typing('\n') {
            documentIsExactly("target(\"demo\", function() end)\n")
        }
    }

    /** A member call, `target:set("kind", "shared")`, opens no scope of its own: Enter just
     *  breaks the line. */
    fun testEnterAfterAMemberCallBuildsNoBodyLine() {
        code {
            """
            target("demo")
            target:set("kind", "shared")<caret>
            """
        }.typing('\n') {
            documentIsExactly("target(\"demo\")\ntarget:set(\"kind\", \"shared\")\n")
        }
    }

    fun testEnterAfterAnUnclosedTargetInANamespaceAtTheEndOfFileUsesBothDepths() {
        code {
            """
            namespace("tools")
                target("demo")<caret>
            """
        }.typing('\n') {
            documentIsExactly("namespace(\"tools\")\n    target(\"demo\")\n        ")
            caretAfterFirst("        ")
        }
    }

    fun testEnterAfterAnUnclosedFunctionHeaderAtTheEndOfFileIndentsItsBody() {
        code {
            """
            function helper()<caret>
            """
        }.typing('\n') {
            documentIsExactly("function helper()\n    ")
            caretAfterFirst("    ")
        }
    }

    fun testEnterAfterAnUnclosedForDoAtTheEndOfFileIndentsItsBody() {
        code {
            """
            for _, name in ipairs({}) do<caret>
            """
        }.typing('\n') {
            documentIsExactly("for _, name in ipairs({}) do\n    ")
            caretAfterFirst("    ")
        }
    }

    fun testTypingColonAfterANameOpensTheMemberLookup() {
        code { """option("a", function () option<caret> end)""" }.editor {
            type(':')

            assertEquals(1, autoPopupRequests)
        }
    }

    fun testTypingColonOfALabelLeavesTheLookupClosed() {
        code { """<caret>""" }.editor {
            type(':')
            type(':')

            assertEquals(0, autoPopupRequests)
        }
    }

    fun testTypingColonAfterADigitLeavesTheLookupClosed() {
        code { """local version = 3<caret>""" }.editor {
            type(':')

            assertEquals(0, autoPopupRequests)
        }
    }

    /** The lookup a dot opens is the platform's own request; the handler adds none. */
    fun testTypingDotAfterANameAsksForTheLookupOnce() {
        code { """local json = import("core<caret>""" }.editor {
            type('.')

            assertEquals(1, autoPopupRequests)
        }
    }

    private fun typeWithHandler(char: Char): TypedHandlerDelegate.Result {
        var result = TypedHandlerDelegate.Result.CONTINUE
        WriteCommandAction.runWriteCommandAction(project) {
            result = handler.charTyped(char, project, myFixture.editor, myFixture.file)
        }
        PsiDocumentManager.getInstance(project).commitDocument(myFixture.editor.document)
        return result
    }

}
