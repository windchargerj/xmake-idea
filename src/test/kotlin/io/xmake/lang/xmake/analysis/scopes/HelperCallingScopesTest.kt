package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.OPTION
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind.TARGET

class HelperCallingScopesTest : XMakeTestCase() {

    fun testMutuallyRecursiveHelpersBothInheritTheTargetAndTheScriptHook() = code {
        """
        local function configure(remaining)
            local function retry()
                if remaining > 0 then configure(remaining - 1) end
            end
            retry()
            on_load(retry)
        end
        target("app")
        configure(1)
        """
    }.editor {
        val (_, recursiveCall, initialCall) = identifiers("configure")
        val registration = identifiers("on_load").single()
        val target = ExecutionScope.Configuration(setOf(TARGET))
        val both = setOf(target, ExecutionScope.Script())

        assertEquals(listOf(target), LookupContext.forIdentifier(initialCall).possibleScopes)
        assertEquals(both, LookupContext.forIdentifier(recursiveCall).possibleScopes.toSet())
        assertEquals(both, LookupContext.forIdentifier(registration).possibleScopes.toSet())
    }

    fun testReorderingTargetAndOptionCallersKeepsTheSamePrimaryScope() {
        val target = """target("app", function() configure() end)"""
        val option = """option("fast", function() configure() end)"""

        fun scopes(first: String, second: String) = LookupContext.forIdentifier(
            identifierAtCaret(
                """
                local function configure()
                    add_de<caret>ps("core")
                end
                $first
                $second
                """.trimIndent(),
            ),
        )

        val targetFirst = scopes(target, option)
        val optionFirst = scopes(option, target)
        val expected = setOf(ExecutionScope.Configuration(setOf(TARGET)), ExecutionScope.Configuration(setOf(OPTION)))
        assertEquals(expected, targetFirst.possibleScopes.toSet())
        assertEquals(expected, optionFirst.possibleScopes.toSet())
        assertEquals(targetFirst.primary, optionFirst.primary)
    }
}
