package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.calls.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.BodyShape
import io.xmake.lang.xmake.ide.closesScopeOnItsLine
import io.xmake.lang.xmake.ide.leavesScopeOpen

class ConfigurationEntryBodyShapeTest : XMakeTestCase() {
    fun testIncompleteEntryRecoversWithoutInventingARequiredName() {
        val file = configureXMakeLua("target(")
        val statement = requireNotNull(PsiTreeUtil.findChildOfType(file, LuaStatement::class.java))
        val call = requireNotNull(statement.call)
        val parsed = requireNotNull(ConfigurationEntryCallParser.parse("target", call))
        assertNull(parsed.entryIssueMessage)
        assertTrue(parsed.isRecoveredScope)
        assertTrue(parsed.opensScope)
    }

    fun testConfigurationBodyDependsOnIndexOne() {
        val cases = mapOf(
            "{}" to BodyShape.TABLE,
            "{kind = dynamic}" to BodyShape.TABLE,
            "{[2] = true, ['1'] = 42}" to BodyShape.TABLE,
            "{nil, true}" to BodyShape.TABLE,
            "{[1] = nil}" to BodyShape.TABLE,
            "{kind = 'binary', false}" to BodyShape.ARRAY,
            "{[1] = {}}" to BodyShape.ARRAY,
            "{[0x1] = false}" to BodyShape.ARRAY,
            "{[1.0] = 'x'}" to BodyShape.ARRAY,
            "{[index] = true}" to BodyShape.DYNAMIC,
            "{value()}" to BodyShape.DYNAMIC,
            "{[1] = nil, true}" to BodyShape.DYNAMIC,
            "false" to BodyShape.DYNAMIC,
            "1" to BodyShape.DYNAMIC,
            "function() end" to BodyShape.FUNCTION,
        )
        val file = configureXMakeLua(cases.keys.joinToString("\n") { "target('demo', $it)" })
        val statements = PsiTreeUtil.findChildrenOfType(file, LuaStatement::class.java)
            .filter { it.call?.calleeName == "target" }
            .sortedBy { it.textOffset }
        assertEquals(cases.size, statements.size)
        for ((statement, case) in statements.zip(cases.entries)) {
            val (body, expected) = case
            val call = requireNotNull(statement.call)
            val parsed = requireNotNull(ConfigurationEntryCallParser.parse("target", call))
            assertEquals(body, expected, parsed.bodyShape)
            val closes = expected == BodyShape.TABLE || expected == BodyShape.FUNCTION
            assertEquals(body, closes, parsed.closesScopeOnReturn)
            assertEquals(body, closes, statement.closesScopeOnItsLine())
            assertEquals(body, !closes, statement.leavesScopeOpen())
        }
    }

    fun testAnEmptyTableClosesTheTargetButAnArrayLeavesItOpen() = code {
        """
        target("one", {})
        add_defines("GLOBAL")
        target("two", {"item"})
        add_defines("LOCAL")
        """
    }.editor {
        val (afterTable, afterArray) = identifiers("add_defines")
        assertEquals(ExecutionScope.Description(), afterTable.domainState().primaryScope)
        assertEquals(
            ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET)),
            afterArray.domainState().primaryScope
        )
    }

    fun testNamespaceClosesOnlyForFunction() {
        val file = configureXMakeLua("namespace('outer', {})\nnamespace('inner', function() end)")
        val (table, callback) = PsiTreeUtil.findChildrenOfType(file, LuaStatement::class.java)
            .sortedBy { it.textOffset }
        assertTrue(table.leavesScopeOpen())
        assertTrue(callback.closesScopeOnItsLine())
    }
}
