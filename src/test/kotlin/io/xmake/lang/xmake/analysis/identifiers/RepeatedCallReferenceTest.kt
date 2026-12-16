package io.xmake.lang.xmake.analysis.identifiers

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes

class RepeatedCallReferenceTest : XMakeTestCase() {
    fun testBuiltinReplacedByLuaHasNoSingleTarget() = checkAmbiguousCall(
        """
        function use() set_ki<caret>nd("binary") end
        use()
        function set_kind(value) return value end
        use()
        """
    )

    fun testLuaReplacedByTheSavedBuiltinHasNoSingleTarget() = checkAmbiguousCall(
        """
        local original = set_kind
        function use() set_ki<caret>nd("binary") end
        function set_kind(value) return value end
        use()
        set_kind = original
        use()
        """
    )

    fun testMixedScopeEntryIsNotClassifiedByItsSpelling() = checkAmbiguousCall(
        """
        function use() tar<caret>get("demo", function() end) end
        use()
        function target(name, body) end
        use()
        """
    )

    fun testTwoLuaDefinitionsDoNotTriggerBuiltinScopeValidation() = checkAmbiguousCall(
        """
        function use() set_ki<caret>nd("binary") end
        option("feature")
            function set_kind(value) return value end
            use()
            function set_kind(value) return value end
            use()
        option_end()
        """
    )

    fun testTwoLuaDefinitionsDoNotProduceAnUnresolvedFunction() = checkAmbiguousCall(
        """
        function use() hel<caret>per() end
        function helper() return 1 end
        use()
        function helper() return 2 end
        use()
        """
    )

    fun testRepeatedBuiltinStillNavigatesAndHighlightsAsAnApi() {
        val scenario = code {
            """
            function use() set_ki<caret>nd("binary") end
            use()
            use()
            """.trimIndent()
        }
        scenario.reference { resolvesTo("set_kind") }
        scenario.highlighting {
            clean()
            caretHas(XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL)
        }
    }

    fun testNewFunctionValuesOfTheSameLocalStillNavigateToItsDeclaration() {
        val scenario = code {
            """
            local function helper() return 1 end
            local function use() hel<caret>per() end
            use()
            helper = function() return 2 end
            use()
            """.trimIndent()
        }
        scenario.reference {
            val target = resolvesTo("helper").navigationElement
            assertEquals(target.containingFile.text.indexOf("helper"), target.textOffset)
        }
        scenario.highlighting {
            clean()
            caretHas(XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL)
        }
    }

    private fun checkAmbiguousCall(source: String) {
        val scenario = code { source.trimIndent() }
        scenario.reference { resolvesNothing() }
        scenario.highlighting {
            clean()
            caretDoesNotHave(
                XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL,
                XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL,
                XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API,
            )
        }
    }
}
