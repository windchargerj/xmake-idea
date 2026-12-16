package io.xmake.lang.xmake.analysis.inference.hooks

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.script.instances.InstanceType

class VerifiedHookParameterTypeInferenceTest : XMakeTestCase() {

    fun testReturnsVerifiedPrimaryTargetHookParameterType() {
        assertVerifiedParameterType(
            """
            target("demo")
                on_load(function (ta<caret>rget)
                    target:name()
                end)
            target_end()
            """,
            expectedType = XMakeType.Instance(InstanceType("target"))
        )
    }

    fun testReturnsVerifiedPrimaryTargetRunHookParameterType() {
        assertVerifiedParameterType(
            """
            target("demo")
                on_run(function (ta<caret>rget)
                    target:name()
                end)
            target_end()
            """,
            expectedType = XMakeType.Instance(InstanceType("target"))
        )
    }

    fun testReturnsVerifiedPrimaryTargetHookParameterTypeFromARecoveredParameter() {
        assertVerifiedParameterType(
            """
            target("demo")
                on_load(function (ta<caret>rget
                    local t = target
                    t:
                end)
            """,
            expectedType = XMakeType.Instance(InstanceType("target"))
        )
    }

    fun testReturnsVerifiedPrimaryOptionBeforeCheckHookParameterType() {
        assertVerifiedParameterType(
            """
            option("feature")
                before_check(function (o<caret>pt)
                    opt:enable(false)
                end)
            option_end()
            """,
            expectedType = XMakeType.Instance(InstanceType("option"))
        )
    }

    fun testDoesNotReturnUnverifiedNonPrimaryFileHookParameterType() {
        assertNoVerifiedParameterType(
            """
            rule("demo")
                before_build_file(function (target, source<caret>file, opt)
                    sourcefile
                end)
            rule_end()
            """
        )
    }

    fun testDoesNotReturnTargetHookSecondParameterType() {
        assertNoVerifiedParameterType(
            """
            target("demo")
                on_build_file(function (target, source<caret>file, opt)
                    sourcefile
                end)
            target_end()
            """
        )
    }

    fun testDoesNotReturnTargetBeforeConfigPrimaryParameterType() {
        assertNoVerifiedParameterType(
            """
            target("demo")
                before_config(function (ta<caret>rget)
                    target:name()
                end)
            target_end()
            """
        )
    }

    fun testDoesNotReturnTargetAfterConfigPrimaryParameterType() {
        assertNoVerifiedParameterType(
            """
            target("demo")
                after_config(function (ta<caret>rget)
                    target:name()
                end)
            target_end()
            """
        )
    }

    fun testDoesNotReturnRuleHookPrimaryParameterType() {
        assertNoVerifiedParameterType(
            """
            rule("demo")
                before_build(function (tar<caret>get)
                    target:name()
                end)
            rule_end()
            """
        )
    }

    fun testDoesNotReturnTaskHookPrimaryParameterType() {
        assertNoVerifiedParameterType(
            """
            task("demo")
                on_run(function (ta<caret>sk)
                    task
                end)
            task_end()
            """
        )
    }

    fun testDoesNotReturnProjectRuleHookPrimaryParameterType() {
        assertNoVerifiedParameterType(
            """
            rule("demo")
                set_kind("project")
                after_build(function (o<caret>pt)
                    opt
                end)
            rule_end()
            """
        )
    }

    fun testDoesNotReturnUnverifiedJobgraphHookParameterType() {
        assertNoVerifiedParameterType(
            """
            rule("demo")
                on_build_files(function (target, job<caret>graph, sourcebatch, opt)
                    jobgraph
                end, {jobgraph = true})
            rule_end()
            """
        )
    }

    fun testDoesNotReturnConfigurationApiFunctionParameterType() {
        assertNoVerifiedParameterType(
            """
            target("demo")
                add_files(function (ta<caret>rget)
                    target:name()
                end)
            target_end()
            """
        )
    }

    fun testDoesNotReturnUnknownHookParameterType() {
        assertNoVerifiedParameterType(
            """
            target("demo")
                on_custom_file(function (ta<caret>rget, sourcefile, opt)
                    target:name()
                end)
            target_end()
            """
        )
    }

    fun testCurrentHookApiNamesAreSeparateFromVerifiedReceiverHooks() {
        val api = project.xmakeAnalysis.catalog
        val scopeKinds = ConfigurationScopeKind.builtins +
            ConfigurationScopeKind.UNKNOWN +
            ConfigurationScopeKind.Custom("xpack")
        scopeKinds.forEach { scopeKind ->
            val currentHookFullNames = VerifiedHookReceiverTypeResolver
                .currentHookApiFullNames(api, scopeKind)
            val verifiedFullNames = VerifiedHookReceiverTypeResolver
                .verifiedPrimaryReceiverHookFullNames(api, scopeKind)

            assertTrue(
                "${scopeKind.toDescriptionKeywordOrNull() ?: "unknown"} verified receiver hook names must come from current hook API names",
                currentHookFullNames.containsAll(verifiedFullNames)
            )
        }

        val currentTargetHookFullNames = VerifiedHookReceiverTypeResolver
            .currentHookApiFullNames(api, ConfigurationScopeKind.TARGET)
        val verifiedTargetFullNames = VerifiedHookReceiverTypeResolver
            .verifiedPrimaryReceiverHookFullNames(api, ConfigurationScopeKind.TARGET)

        assertTrue(
            "target.before_config exists in the current hook API names",
            currentTargetHookFullNames.contains("target.before_config")
        )
        assertTrue(
            "target.after_config exists in the current hook API names",
            currentTargetHookFullNames.contains("target.after_config")
        )
        assertFalse(
            "target.add_files is not a hook API name",
            currentTargetHookFullNames.contains("target.add_files")
        )
        assertFalse(verifiedTargetFullNames.contains("target.before_config"))
        assertFalse(verifiedTargetFullNames.contains("target.after_config"))
    }

    private fun assertVerifiedParameterType(source: String, expectedType: XMakeType) {
        assertEquals(expectedType, resolveVerifiedParameterType(source))
    }

    private fun assertNoVerifiedParameterType(source: String) {
        assertNull(resolveVerifiedParameterType(source))
    }

    private fun resolveVerifiedParameterType(source: String): XMakeType? {
        val identifier = identifierAtCaret(source.trimIndent())
        return VerifiedHookParameterTypeInference.resolveVerifiedParameterType(identifier, project.xmakeAnalysis.catalog)
    }
}
