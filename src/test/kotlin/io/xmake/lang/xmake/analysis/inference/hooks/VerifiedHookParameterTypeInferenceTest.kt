package io.xmake.lang.xmake.analysis.inference.hooks

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.isScriptRegistration
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.project.language.XMakeApis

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

    fun testDirectHookRequiresRegistrationEvenWithAVerifiedReceiver() {
        val source = """
            target("demo")
                on_load(function (re<caret>ceiver) end)
            target_end()
        """
        val instances = XMakeApis(scriptInstanceApis = listOf("target:name"))
        publishXMakeApis(instances)
        assertNull(receiverType(ConfigurationScopeKind.TARGET, "on_load"))
        assertNoVerifiedParameterType(source)

        publishXMakeApis(instances.copy(descriptionScopeApis = listOf("target.on_load")))
        assertEquals("target", receiverType(ConfigurationScopeKind.TARGET, "on_load"))
        assertVerifiedParameterType(source, XMakeType.Instance(InstanceType("target")))
    }

    fun testRegisteredTargetApisWithoutReceiverEvidence() {
        val catalog = project.xmakeAnalysis.catalog
        val target = ConfigurationScopeKind.TARGET
        for (name in listOf("before_config", "after_config", "add_files")) {
            val declaration = catalog.findByFullName("target.$name")
            assertEquals(name, ApiType.DescriptionApi.ConfigurationItem(target), declaration?.type)
            assertNull(name, receiverType(target, name))
        }
        assertTrue(isScriptRegistration("before_config"))
        assertTrue(isScriptRegistration("after_config"))
        assertFalse(isScriptRegistration("add_files"))
    }

    fun testHookMustBeRegisteredInTheRequestedScope() {
        publishXMakeApis(
            XMakeApis(
                descriptionScopeApis = listOf("package.on_load"),
                scriptBuiltinModuleApis = listOf("target.on_load"),
                scriptInstanceApis = listOf("target:name", "package:name")
            )
        )
        assertNull(receiverType(ConfigurationScopeKind.TARGET, "on_load"))
        assertEquals("package", receiverType(ConfigurationScopeKind.PACKAGE, "on_load"))
        assertNoVerifiedParameterType("""target("demo", {on_load = function(re<caret>ceiver) end})""")
        assertVerifiedParameterType(
            """package("demo", {on_load = function(re<caret>ceiver) end})""",
            XMakeType.Instance(InstanceType("package"))
        )
    }

    fun testTableHookRequiresItsOwnInstanceType() {
        val hooks = XMakeApis(
            descriptionScopeApis = listOf("toolchain.on_load"),
            scriptInstanceApis = listOf("target:name")
        )
        val source = """toolchain("demo", {load = function(re<caret>ceiver) end})"""
        publishXMakeApis(hooks)
        assertNull(receiverType(ConfigurationScopeKind.TOOLCHAIN, "on_load"))
        assertNoVerifiedParameterType(source)

        publishXMakeApis(hooks.copy(scriptInstanceApis = listOf("toolchain:name")))
        assertEquals("toolchain", receiverType(ConfigurationScopeKind.TOOLCHAIN, "on_load"))
        assertVerifiedParameterType(source, XMakeType.Instance(InstanceType("toolchain")))
    }

    fun testReceiverEvidenceDoesNotTransferBetweenScopes() {
        publishXMakeApis(
            XMakeApis(
                descriptionScopeApis = listOf("option.on_load", "rule.on_load", "task.on_run", "xpack.on_load"),
                scriptInstanceApis = listOf("option:name", "rule:name", "task:name", "xpack:name")
            )
        )
        assertNull(receiverType(ConfigurationScopeKind.OPTION, "on_load"))
        assertNull(receiverType(ConfigurationScopeKind.RULE, "on_load"))
        assertNull(receiverType(ConfigurationScopeKind.TASK, "on_run"))
        assertNull(receiverType(ConfigurationScopeKind.Custom("xpack"), "on_load"))
        assertNull(receiverType(ConfigurationScopeKind.UNKNOWN, "on_load"))
    }

    private fun receiverType(scopeKind: ConfigurationScopeKind, hookName: String): String? =
        VerifiedHookReceiverTypeResolver.resolveReceiverType(scopeKind, hookName, project.xmakeAnalysis.catalog)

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
