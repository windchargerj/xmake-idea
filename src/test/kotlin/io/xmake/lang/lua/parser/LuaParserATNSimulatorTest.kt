package io.xmake.lang.lua.parser

import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import java.util.concurrent.CancellationException
import org.antlr.v4.runtime.CharStreams
import org.antlr.v4.runtime.CommonTokenStream
import org.antlr.v4.runtime.Token
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class LuaParserATNSimulatorTest {

    @Test
    fun `statement prediction preserves calls when a later argument group is incomplete`() {
        for (source in listOf("plain(", "plain().run(", "plain():run(", "plain(x,).run()")) {
            val parser = parserFor(LuaLexer(CharStreams.fromString(source)))
            val statement = parser.start_().chunk().block().stat().first()
            assertNotNull(source, statement.functioncall())
            assertEquals(source, "plain", statement.functioncall().start.text)
            assertEquals(source, "(", statement.functioncall().args().first().start.text)
        }
    }

    @Test
    fun `cancellation during prediction propagates and restores the input position`() {
        val cancellation = CancellationException()
        val lexer = object : LuaLexer(CharStreams.fromString("plain(a, b, stop)")) {
            override fun nextToken(): Token = super.nextToken().also {
                if (it.text == "stop") throw cancellation
            }
        }
        val parser = parserFor(lexer)
        val input = parser.inputStream
        val first = input.LT(1)
        val target = requireNotNull(LuaParserATNSimulator.computeRecoveryTarget(parser.atn))
        assertEquals(LuaParser.RULE_stat, parser.atn.getDecisionState(target.statementDecision).ruleIndex)
        try {
            parser.interpreter.adaptivePredict(input, target.statementDecision, null)
            fail("Prediction ignored cancellation")
        } catch (failure: CancellationException) {
            assertSame(cancellation, failure)
        }
        assertSame(first, input.LT(1))
    }

    private fun parserFor(lexer: LuaLexer): LuaParser {
        val parser = LuaParser(CommonTokenStream(lexer))
        parser.removeErrorListeners()
        parser.errorHandler = LuaParserErrorStrategy()
        parser.interpreter = LuaParserATNSimulator(
            parser,
            parser.atn,
            parser.interpreter.decisionToDFA,
            parser.interpreter.sharedContextCache,
        )

        return parser
    }
}
