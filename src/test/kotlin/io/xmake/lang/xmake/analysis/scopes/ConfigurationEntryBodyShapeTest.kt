package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.calls.ConfigurationEntryCallParser
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.BodyShape
import io.xmake.lang.xmake.ide.closesScopeOnItsLine
import io.xmake.lang.xmake.ide.leavesScopeOpen

class ConfigurationEntryBodyShapeTest : XMakeTestCase() {
    fun testIncompleteEntryRecoversWithoutInventingARequiredName() {
        val call = requireNotNull(statement("target(").call)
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
        for ((body, expected) in cases) {
            val statement = statement("target('demo', $body)")
            val call = requireNotNull(statement.call)
            val parsed = requireNotNull(ConfigurationEntryCallParser.parse("target", call))
            assertEquals(body, expected, parsed.bodyShape)
            val entry = DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.TARGET)
            assertEquals(parsed, ConfigurationEntryCallParser.parse(entry, "target", call))
            assertEquals(body, parsed.closesScopeOnReturn, statement.closesScopeOnItsLine())
            assertEquals(body, !parsed.closesScopeOnReturn, statement.leavesScopeOpen())
        }
    }

    fun testDomainAfterTargetTableBody() {
        for ((body, expected) in listOf("""{"item"}""" to DomainKind.CONFIGURATION, "{}" to DomainKind.DESCRIPTION)) {
            val file = configureXMakeLua(
                """
                target("a", $body)
                add_defines("FEATURE")
                """.trimIndent()
            )
            val state = file.domainStateAt(file.text.indexOf("add_defines"))
            assertEquals(body, expected, state.primaryScope.domain)
        }
    }

    fun testNamespaceClosesOnlyForFunction() {
        assertTrue(statement("namespace('demo', {})").leavesScopeOpen())
        assertTrue(statement("namespace('demo', function() end)").closesScopeOnItsLine())
    }

    private fun statement(code: String): LuaStatement =
        requireNotNull(PsiTreeUtil.findChildOfType(configureXMakeLua(code), LuaStatement::class.java))
}
