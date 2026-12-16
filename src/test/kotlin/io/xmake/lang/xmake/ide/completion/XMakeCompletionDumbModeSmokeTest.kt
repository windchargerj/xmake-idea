package io.xmake.lang.xmake.ide.completion

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbService
import com.intellij.testFramework.DumbModeTestUtils
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.completionAnswer

class XMakeCompletionDumbModeSmokeTest : XMakeTestCase() {

    private fun runInDumbModeOnEdt(block: () -> Unit) {
        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            val application = ApplicationManager.getApplication()
            if (application.isDispatchThread) {
                block()
            } else {
                application.invokeAndWait { block() }
            }
        }
    }

    private fun completeInDumbMode(source: String): List<String> {
        lateinit var lookupStrings: List<String>
        code { source }.editor {
            runInDumbModeOnEdt {
                assertTrue(DumbService.getInstance(project).isDumb)
                lookupStrings = completeBasic().items
            }
        }
        return lookupStrings
    }

    private fun assertDumbFallbackCompletion(
        code: String,
        expectedKeyword: String,
        unexpected: Collection<String>
    ) {
        val lookupStrings = completeInDumbMode(code)
        assertTrue(
            "Expected Lua keyword fallback '$expectedKeyword' in dumb mode but got: $lookupStrings",
            lookupStrings.contains(expectedKeyword)
        )
        assertDoesntContain(lookupStrings, unexpected)
    }

    private fun assertNoDumbSemanticCompletion(
        code: String,
        unexpected: Collection<String>
    ) {
        val lookupStrings = completeInDumbMode(code)
        assertDoesntContain(lookupStrings, unexpected)
    }

    private fun assertNoDumbFallbackKeyword(
        code: String,
        unexpectedKeyword: String = "function",
        unexpected: Collection<String> = emptyList()
    ) {
        val lookupStrings = completeInDumbMode(code)
        assertFalse(
            "Expected no Lua keyword fallback '$unexpectedKeyword' in dumb mode but got: $lookupStrings",
            lookupStrings.contains(unexpectedKeyword)
        )
        assertDoesntContain(lookupStrings, unexpected)
    }

    fun testLuaKeywordFallbackRunsInDumbModeWhereLexicallyAllowed() {
        assertDumbFallbackCompletion(
            code = "f<caret>",
            expectedKeyword = "function",
            unexpected = listOf("target", "add_files", "set_project", "try")
        )
        assertDumbFallbackCompletion(
            code = """
            target("test")
                on_load(function (target)
                    inherit("core.base.json")
                    e<caret>
                end)
            """,
            expectedKeyword = "else",
            unexpected = listOf("encode", "decode", "loadfile")
        )
        assertDumbFallbackCompletion(
            code = """
            -- " unfinished comment
            f<caret>
            """,
            expectedKeyword = "function",
            unexpected = listOf("target", "add_files")
        )

        assertDumbFallbackCompletion(
            code = """
            local text = [[ " ]] f<caret>
            """,
            expectedKeyword = "function",
            unexpected = listOf("target", "add_files")
        )

        assertDumbFallbackCompletion(
            code = """
            --[[ " ]] f<caret>
            """,
            expectedKeyword = "function",
            unexpected = listOf("target", "add_files")
        )
    }

    fun testSemanticCompletionDoesNotRunInDumbMode() {
        assertNoDumbSemanticCompletion(
            code = "tar<caret>",
            unexpected = listOf("target")
        )
        assertNoDumbSemanticCompletion(
            """
            target("test")
                set_<caret>
            """,
            unexpected = listOf("set_kind", "set_policy", "set_values")
        )
        assertNoDumbSemanticCompletion(
            code = """
            target("test")
                on_load(function (target)
                    target:<caret>
                end)
            """,
            unexpected = listOf("name", "kind", "targetfile", "join")
        )
        assertNoDumbSemanticCompletion(
            code = """
            target("test")
                on_load(function (target)
                    import("core.base.json")
                    json.<caret>
                end)
            """,
            unexpected = listOf("encode", "decode", "loadfile", "join")
        )
        assertNoDumbSemanticCompletion(
            code = """
            target("test")
                on_load(function (target)
                    local function build_target()
                    end
                    local foo_value = 1
                    foo_<caret>
                end)
            """,
            unexpected = listOf("foo_value", "build_target", "add_files")
        )
        assertNoDumbSemanticCompletion(
            code = """
            target("test")
                on_load(function (target)
                    import("core.base.json")
                    j<caret>
                end)
            """,
            unexpected = listOf("json", "encode", "decode")
        )
        assertNoDumbSemanticCompletion(
            code = """
            target("test")
                on_load(function (target)
                    import("core.ba<caret>")
                end)
            """,
            unexpected = listOf("base", "cache", "project")
        )
        assertNoDumbSemanticCompletion(
            code = """
            set_policy("c<caret>")
            """,
            unexpected = listOf("check.auto_ignore_flags", "compatibility.version", "core")
        )
    }

    fun testDumbMemberAccessStopsWordCompletionFromInsertingAnUnrelatedName() {
        code {
            targetHook(body = "local fixtureName = 42\nmath.fi<caret>")
        }.editor {
            runInDumbModeOnEdt {
                assertTrue(DumbService.getInstance(project).isDumb)
                val before = editor.document.text
                val offset = caretOffset
                val answer = completionAnswer()
                assertTrue(answer.unfilteredValues.isEmpty())
                assertTrue("Member access must stop other contributors", answer.stopped)
                completeBasic().empty()
                view().documentIsExactly(before).caretAt(offset)
            }
        }
    }

    fun testStringAndMemberAccessContextsDoNotOfferFallbackInDumbMode() {
        assertNoDumbFallbackKeyword(
            code = """
            local text = [[ f<caret> ]]
            """
        )
        assertNoDumbFallbackKeyword(
            code = """
            local text = "f<caret>"
            """
        )

        assertNoDumbFallbackKeyword(
            code = """
            target("test")
                on_load(function (target)
                    target:f<caret>
                end)
            """,
            unexpected = listOf("name", "kind", "targetfile", "join")
        )
    }
}
