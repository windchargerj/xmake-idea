package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.completionParametersAt
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemantic
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.ide.completion.context.CompletionContext

class CompletionContextDetectorTest : XMakeTestCase() {

    fun testDetectsImportPathStringContext() {
        val context = detectContext(
            """
            target("demo")
                on_load(function (target)
                    import("core.ba<caret>")
                end)
            target_end()
            """.trimIndent()
        )

        assertInstanceOf(context, CompletionContext.ArgumentValue::class.java)
        assertEquals(
            "core.ba",
            (context as CompletionContext.ArgumentValue).prefix,
        )
    }

    fun testOptionOnlyApiDoesNotSelectAnArgumentValueContextAtTheDescriptionRoot() {
        // The Lua keyword fallback may still supply true and false at the caret.
        assertNotArgumentValue("set_showmenu(<caret>)")
    }

    fun testDetectsSetPolicyNameStringContext() {
        val context = detectContext(
            """
            set_policy("build.c++.m<caret>")
            """.trimIndent()
        )

        assertInstanceOf(context, CompletionContext.ArgumentValue::class.java)
        assertEquals("build.c++.m", (context as CompletionContext.ArgumentValue).prefix)
    }

    fun testShadowedSetPolicyCallDoesNotDetectPolicyNameContext() {
        assertNotArgumentValue(
            """
            local function set_policy()
            end
            set_policy("c<caret>")
            """.trimIndent()
        )

        assertNotArgumentValue(
            """
            local set_policy = function()
            end
            set_policy("c<caret>")
            """.trimIndent()
        )
    }

    fun testMemberSetPolicyCallDoesNotDetectPolicyNameContext() {
        assertNotArgumentValue(
            """
            helper.set_policy("c<caret>")
            """.trimIndent()
        )
    }

    fun testShadowedImportCallDoesNotDetectImportPathStringContext() {
        assertNotArgumentValue(
            """
            target("demo")
                on_load(function (target)
                    local function import()
                    end
                    import("core.ba<caret>")
                end)
            target_end()
            """
        )

        assertNotArgumentValue(
            """
            target("demo")
                on_load(function (target)
                    local import = function()
                    end
                    import("core.ba<caret>")
                end)
            target_end()
            """
        )
    }

    fun testShadowedAddImportsCallDoesNotDetectImportPathStringContext() {
        assertNotArgumentValue(
            """
            target("demo")
                local add_imports = function()
                end
                add_imports("core.ba<caret>")
            target_end()
            """
        )
    }

    fun testMemberImportCallDoesNotDetectImportPathStringContext() {
        assertNotArgumentValue(
            """
            target("demo")
                on_load(function (target)
                    import.helper("core.ba<caret>")
                end)
            target_end()
            """
        )
    }

    fun testDetectsIdentifierContext() {
        val context = detectContext(
            """
            target("demo")
                on_load(function (target)
                    local marker = <caret>true
                end)
            target_end()
            """.trimIndent()
        )

        assertSame(CompletionContext.Identifier, context)
    }

    fun testDetectsHookParameterMemberAccessContext() {
        val context = detectContext(
            """
            target("demo")
                on_load(function (target)
                    target:na<caret>
                end)
            target_end()
            """.trimIndent()
        )

        assertInstanceOf(context, CompletionContext.MemberAccess::class.java)
        val memberAccess = context as CompletionContext.MemberAccess
        assertEquals("target", memberAccess.receiverPath)
        assertEquals(MemberCallKind.INSTANCE_METHOD, memberAccess.memberCallKind)
    }

    fun testTheFieldOfATableArgumentIsNotAValueOfTheCallSArgument() {
        // The value of a boolean option is a boolean, not a warning level; a table nested in a
        // field is no argument of the call either.
        listOf(
            """set_warnings("all", {public = <caret>})""",
            """set_warnings("all", {public = tr<caret>})""",
        ).forEach { code ->
            val value = assertInstanceOf(detectContext(code), CompletionContext.ArgumentValue::class.java)
            assertEquals(ArgumentSemantic.BOOLEAN_VALUE, value.semantic)
        }
        assertNotArgumentValue(
            """
            set_warnings("all", {public = {tr<caret>}})
            """.trimIndent()
        )
        // A table that has `key = value` fields is keyed: its next slot is a key too.
        assertNotArgumentValue(
            """
            set_warnings("all", {public = true, <caret>})
            """.trimIndent()
        )
    }

    fun testTheArrayPartOfATableArgumentIsItsArgumentValue() {
        val context = detectContext(
            """
            is_mode({"x", <caret>})
            """.trimIndent()
        )

        val value = assertInstanceOf(context, CompletionContext.ArgumentValue::class.java)
        assertEquals(ArgumentSemantic.MODE_NAME, value.semantic)
        assertEquals(0, value.ordinal)
    }

    private fun detectContext(code: String): CompletionContext {
        var result: CompletionContext? = null
        this.code { code }.editor {
            val parameters = completionParametersAt(position, file, caretOffset, editor)
            result = CompletionContextDetector.detect(parameters)
        }
        return requireNotNull(result)
    }

    private fun assertNotArgumentValue(code: String) {
        val context = detectContext(code.trimIndent())
        assertFalse(
            "Expected no argument-value context, got $context",
            context is CompletionContext.ArgumentValue
        )
    }
}
