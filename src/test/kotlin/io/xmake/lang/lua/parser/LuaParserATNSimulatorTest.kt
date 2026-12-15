package io.xmake.lang.lua.parser

import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import org.antlr.v4.runtime.CharStreams
import org.antlr.v4.runtime.CommonTokenStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LuaParserATNSimulatorTest {

    @Test
    fun `computes statement functioncall recovery target from atn topology`() {
        val parser = LuaParser(CommonTokenStream(LuaLexer(CharStreams.fromString(""))))

        val target = LuaParserATNSimulator.computeRecoveryTarget(parser.atn)

        assertNotNull(target)
        target!!
        assertEquals(
            LuaParser.RULE_stat,
            parser.atn.getDecisionState(target.statementDecision).ruleIndex,
        )
        assertEquals(3, target.functioncallStatementAlt)
    }

    @Test
    fun `unambiguous parenthesized call start keeps functioncall statement recovery`() {
        val parser = LuaParser(CommonTokenStream(LuaLexer(CharStreams.fromString("plain("))))
        parser.interpreter = LuaParserATNSimulator(
            parser,
            parser.atn,
            parser.interpreter.decisionToDFA,
            parser.interpreter.sharedContextCache,
        )

        assertTrue(parser.start_().toStringTree(parser).contains("(functioncall"))
    }
}
