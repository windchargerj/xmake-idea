package io.xmake.lang.xmake.ide.annotation

import com.intellij.lang.annotation.HighlightSeverity
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.ide.annotation.diagnostics.XMakeSemanticProblemGroup

/** Half-typed code: the parser owns the syntax error, the semantic overlay stays quiet unless it
 *  has a real xmake verdict. */
class XMakeIncompleteInputTest : XMakeTestCase() {

    fun testClosingAnEmptyCallClearsTheSyntaxError() {
        configureXMakeLua("target(<caret>")
        val error = myFixture.doHighlighting(HighlightSeverity.ERROR).single()
        assertEquals("Expected ')'", error.description)
        assertFalse(error.problemGroup?.problemName == XMakeSemanticProblemGroup.NAME)

        myFixture.type(')')
        myFixture.checkResult("target()<caret>")
        assertEmpty(myFixture.doHighlighting(HighlightSeverity.WEAK_WARNING))
    }

    fun testAnUnclosedCallAddsNoSemanticError() {
        code {
            """
            target("demo"
            """.trimIndent()
        }.highlighting {
            noSemanticErrors()
        }
    }

    fun testAnUnclosedAssignmentAddsNoSemanticError() {
        code {
            """
            local value =
            """.trimIndent()
        }.highlighting {
            noSemanticErrors()
        }
    }

    fun testAnUnclosedScopeTableAddsNoSemanticError() {
        code {
            """
            option("fast", {
            """.trimIndent()
        }.highlighting {
            noSemanticErrors()
        }
    }

    fun testAnUnclosedNestedCallAddsNoSemanticError() {
        code {
            """
            target("demo")
                set_kind("binary"
            """.trimIndent()
        }.highlighting {
            noSemanticErrors()
        }
    }

    fun testAnUnclosedPolicyCallAddsNoSemanticError() {
        code {
            """
            set_policy("check.auto_ignore_flags",
            """.trimIndent()
        }.highlighting {
            noSemanticErrors()
        }
    }

    /** `on_load(function` typed and abandoned: everything after it sits in parser recovery,
     *  so domain validation stays silent until the call closes. */
    fun testCallsAfterAnUnclosedCallbackStaySilent() {
        code {
            """
            on_load(function
            target_end()

            set_showmenu(true)
            """.trimIndent()
        }.highlighting {
            noSemanticErrors()
        }
    }

    /** In the option scope the same shape keeps the real verdict: on_load is not an option
     *  API, set_showmenu is, and the unclosed call reports only as syntax. */
    fun testOptionScopedHalfCallbackKeepsTheRealVerdict() {
        code {
            """
            option("fast")
                set_showmenu(true)
                on_load(function
            target_end()
            """.trimIndent()
        }.highlighting {
            onlySemanticErrorsAt("on_load")
            semanticErrorAt("on_load").contains("not available in configuration domain (option)")
        }
    }
    fun testAnUnclosedHookKeepsTheRealScopeError() {
        code {
            """
            target("demo")
                on_load(function(target)
                    add_files("src/*.c")
            """.trimIndent()
        }.highlighting {
            onlySemanticErrorsAt("add_files")
            semanticErrorAt("add_files").contains("not available in script domain")
        }
    }

    fun testAHalfTypedMemberAccessAddsNoUnresolvedName() {
        code {
            """
            target("demo")
                on_load(function(target)
                    target:name
            """.trimIndent()
        }.highlighting {
            noSemanticErrors()
        }
    }
}

