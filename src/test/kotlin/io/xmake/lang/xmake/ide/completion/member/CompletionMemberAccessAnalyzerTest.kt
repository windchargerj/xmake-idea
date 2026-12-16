package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.completionParameters
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.site.CompletionSite

/**
 * Member-access analyzer contract for completion dispatch.
 *
 * This suite validates repository-local member access extraction, including
 * imported aliases and verified receiver lifting.
 */
class CompletionMemberAccessAnalyzerTest : XMakeTestCase() {

    fun testTreatsImportedAliasAsValidModule() {
        val result = detectMemberContext(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "j"})
                    j.<caret>
                end)
            target_end()
            """.trimIndent()
        )

        val module = assertInstanceOf(result, CompletionContext.MemberAccess.Module::class.java)
        assertEquals("core.base.json", module.receiver.path.value)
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

        assertNull(result)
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

        val instance = assertInstanceOf(result, CompletionContext.MemberAccess.Instance::class.java)
        assertEquals("target", instance.type.value)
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

        val instance = assertInstanceOf(result, CompletionContext.MemberAccess.Instance::class.java)
        assertEquals("target", instance.type.value)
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

    private fun detectMemberContext(code: String): CompletionContext.MemberAccess? {
        var result: CompletionContext.MemberAccess? = null
        this.code { code }.editor {
            val parameters = completionParameters()
            result = CompletionMemberAccessAnalyzer.detect(requireNotNull(CompletionSite.from(parameters)))
        }
        return result
    }
}
