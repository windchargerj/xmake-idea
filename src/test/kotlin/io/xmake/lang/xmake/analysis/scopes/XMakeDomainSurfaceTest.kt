package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.OPTION
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.PACKAGE
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.RULE
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.TARGET
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.TASK
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.TOOLCHAIN

class XMakeDomainSurfaceTest : XMakeTestCase() {

    fun testBuiltinScopesKeepTheirOwnConfigurationThroughTheClosingCall() = code {
        """
        set_project("demo")
        option("fast")
            set_showmenu(true)
        option_end()
        package("zlib")
            set_homepage("https://zlib.net")
        package_end()
        rule("assets")
            set_extensions(".asset")
        rule_end()
        task("report")
            set_category("action")
        task_end()
        toolchain("clang")
            set_toolset("cc", "clang")
        toolchain_end()
        target("app")
            set_kind("binary")
        target_end()
        add_defines("GLOBAL")
        """
    }.editor {
        val projectCall = identifiers("set_project").single()
        val global = projectCall.domainState()
        assertEquals(ExecutionScope.Description(), global.primaryScope)
        assertEquals(DomainEvidenceSource.PARSED, global.region.evidenceSource)
        assertEquals(file.xmakeScopes().fileIdentity, global.location.fileIdentity)
        assertEquals(projectCall.textOffset, global.location.offset)
        assertTrue(requireNotNull(global.location.rangeSpan).contains(projectCall.textOffset))
        assertEquals(ExecutionScope.Description(), identifiers("add_defines").single().domainState().primaryScope)

        fun checkScope(kind: ConfigurationScopeKind, body: String, end: String) {
            val expected = ExecutionScope.Configuration(setOf(kind))
            val opening = identifiers(end.removeSuffix("_end")).single()
            assertEquals(opening.text, expected, opening.domainState().primaryScope)
            assertEquals(body, expected, identifiers(body).single().domainState().primaryScope)
            assertEquals(end, expected, identifiers(end).single().domainState().primaryScope)
        }
        checkScope(OPTION, "set_showmenu", "option_end")
        checkScope(PACKAGE, "set_homepage", "package_end")
        checkScope(RULE, "set_extensions", "rule_end")
        checkScope(TASK, "set_category", "task_end")
        checkScope(TOOLCHAIN, "set_toolset", "toolchain_end")
        checkScope(TARGET, "set_kind", "target_end")
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
    }

    fun testEachHookRunsAsScriptAndLeavesTheTargetActive() = code {
        """
        target("app")
            on_load(function(t) print(t:name()) end)
            on_config(function(t) print(t) end)
            before_build(function(t) print(t) end)
            after_build(function(t) print(t) end)
            before_link(function(t) print(t) end)
            after_link(function(t) print(t) end)
            set_kind("binary")
        target_end()
        """
    }.editor {
        val calls = identifiers("print")
        assertEquals(6, calls.size)
        for (call in calls) {
            assertEquals("print at ${call.textOffset}", ExecutionScope.Script(), call.domainState().primaryScope)
        }
        assertEquals(ExecutionScope.Script(), identifiers("name").single().domainState().primaryScope)
        val kind = identifiers("set_kind").single().domainState()
        assertEquals(TARGET, kind.primaryScope.configurationScopeKind)
        val issues = file.xmakeScopes().issues
        assertTrue(issues.toString(), issues.isEmpty())
    }

    fun testUppercaseTargetDoesNotOpenAConfiguration() = code {
        """
        TARGET("x")
        set_kind("binary")
        target_end()
        """
    }.editor {
        assertEquals(ExecutionScope.Description(), identifiers("set_kind").single().domainState().primaryScope)
        assertTrue(file.xmakeScopes().regions.none { it.lookupView.primary.isConfiguration })
        val close = identifiers("target_end").single()
        assertEquals(close.textOffset, file.xmakeScopes().issues.single().location?.rangeStartOffset)
    }

    fun testRuntimeRegisteredScopeClosesAtItsOwnEnd() {
        publishXMakeApis(recordedApis { it.copy(projectScopeKinds = it.projectScopeKinds + "xpack") })
        code {
            """
            xpack("a")
                set_kind("binary")
            xpack_end()
            set_project("demo")
            """
        }.editor {
            val region = file.xmakeScopes().regions.single { it.lookupView.primary.isConfiguration }
            assertEquals(region, identifiers("set_kind").single().domainState().region)
            assertEquals(ConfigurationScopeKind.Custom("xpack"), region.configurationScopeKind)
            assertEquals(0, region.rangeStartOffset)
            assertEquals(file.text.indexOf("xpack_end()") + "xpack_end()".length, region.rangeEndOffset)
            assertEquals(ExecutionScope.Description(), identifiers("set_project").single().domainState().primaryScope)
        }
    }
}
