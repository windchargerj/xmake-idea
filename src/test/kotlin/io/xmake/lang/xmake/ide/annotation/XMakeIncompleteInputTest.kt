package io.xmake.lang.xmake.ide.annotation

import com.intellij.lang.annotation.HighlightSeverity
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.ide.annotation.diagnostics.XMakeSemanticProblemGroup

/** Syntax recovery should preserve diagnostics wherever the Lua structure still gives a reliable scope. */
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

    fun testAMissingParenBeforeALocalKeepsTheTargetScope() {
        code {
            """
            target("app"
            local visible = true
            set_showmenu(visible)
            unknown_after_target()
            """.trimIndent()
        }.highlighting {
            onlySemanticErrorsAt("set_showmenu", "unknown_after_target")
            semanticErrorAt("set_showmenu").contains("not available in configuration domain (target)")
            semanticErrorAt("unknown_after_target").contains("Unresolved function")
        }
    }

    fun testAnExtraArgumentTokenDoesNotSilenceLaterStatements() {
        code {
            """
            local function f(x) end
            f("x" true)
            local visible = true
            set_showmenu(visible)
            unknown_after_call()
            """.trimIndent()
        }.highlighting {
            errorAt("true")
            onlySemanticErrorsAt("set_showmenu", "unknown_after_call")
            semanticErrorAt("set_showmenu").contains("not available in description domain")
            semanticErrorAt("unknown_after_call").contains("Unresolved function")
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

    /** Recovery consumes target_end as part of the unfinished function header. */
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

    fun testABrokenParameterListOnlySilencesItsOwnCallback() {
        code {
            """
            target("app")
                on_load(function(
                    local visible = true
                    set_showmenu(visible)
                    unknown_inside()
                end)
                set_showmenu(true)
                unknown_outside()
            """.trimIndent()
        }.highlighting {
            onlySemanticErrorsAt("set_showmenu", "unknown_outside")
            semanticErrorAt("set_showmenu").contains("not available in configuration domain (target)")
            semanticErrorAt("unknown_outside").contains("Unresolved function")
        }
    }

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
                    unknown_in_hook()
            """.trimIndent()
        }.highlighting {
            onlySemanticErrorsAt("add_files", "unknown_in_hook")
            semanticErrorAt("add_files").contains("not available in script domain")
            semanticErrorAt("unknown_in_hook").contains("Unresolved function")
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

