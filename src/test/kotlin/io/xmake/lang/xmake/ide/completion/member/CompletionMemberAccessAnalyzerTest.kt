package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.ide.completion.CompletionLookupContextResolver
import io.xmake.lang.xmake.ide.completion.context.CompletionContext

/**
 * Member-access analyzer contract for completion dispatch.
 *
 * This suite validates repository-local member access extraction, including
 * imported aliases and verified receiver lifting.
 */
class CompletionMemberAccessAnalyzerTest : XMakeTestCase() {

    fun testTreatsImportedAliasAsValidModule() {
        assertTrue(
            isValidModuleAtCaret(
                moduleName = "j",
                code = """
                target("demo")
                    on_load(function (target)
                        import("core.base.json", {alias = "j"})
                        j.<caret>
                    end)
                target_end()
                """
            )
        )
    }

    fun testLocalBindingShadowsImportedAliasForMemberAccess() {
        val result = detectMemberContext(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "j"})
                    local j = {}
                    j.<caret>
                end)
            target_end()
            """.trimIndent()
        )

        assertTrue(
            result == null ||
                    result.memberCallKind != MemberCallKind.MODULE_MEMBER ||
                    result.receiverPath != "core.base.json"
        )
    }

    fun testDetectsInstanceMethodContextFromVerifiedHookParameter() {
        val result = detectMemberContext(
            """
            target("demo")
                on_load(function (target)
                    target:na<caret>
                end)
            target_end()
            """.trimIndent()
        )

        assertNotNull(result)
        assertEquals("target", result?.receiverPath)
        assertEquals(MemberCallKind.INSTANCE_METHOD, result?.memberCallKind)
    }

    fun testLocalAliasOfVerifiedHookParameterUsesInstanceMethodContext() {
        val result = detectMemberContext(
            """
            target("demo")
                on_load(function (target)
                    local t = target
                    t:na<caret>
                end)
            target_end()
            """.trimIndent()
        )

        assertNotNull(result)
        assertEquals("target", result?.receiverPath)
        assertEquals(MemberCallKind.INSTANCE_METHOD, result?.memberCallKind)
    }

    fun testDoesNotTreatBareXMakeNameAsResolvedInstanceMethodWithoutLuaBinding() {
        val result = detectMemberContext(
            """
            target("demo")
                on_load(function ()
                    target:na<caret>
                end)
            target_end()
            """.trimIndent()
        )

        assertNull(result)
    }

    private fun isValidModuleAtCaret(moduleName: String, code: String): Boolean {
        var result = false
        this.code { code }.editor {
            result = CompletionMemberAccessAnalyzer.isValidModule(
                moduleName,
                position,
                xmakeFile,
                CompletionLookupContextResolver.inferLookupView(xmakeFile, caretOffset)
            )
        }
        return result
    }

    private fun detectMemberContext(code: String): CompletionContext.MemberAccess? {
        var result: CompletionContext.MemberAccess? = null
        this.code { code }.editor {
            result = CompletionMemberAccessAnalyzer.detectContext(
                position,
                editor,
                xmakeFile,
                CompletionLookupContextResolver.inferLookupView(xmakeFile, caretOffset)
            )
        }
        return result
    }
}
