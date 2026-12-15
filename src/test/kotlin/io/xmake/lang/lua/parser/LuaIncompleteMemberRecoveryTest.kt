package io.xmake.lang.lua.parser

import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import org.antlr.v4.runtime.BaseErrorListener
import org.antlr.v4.runtime.CharStreams
import org.antlr.v4.runtime.CommonTokenStream
import org.antlr.v4.runtime.RecognitionException
import org.antlr.v4.runtime.Recognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LuaIncompleteMemberRecoveryTest {

    private class ErrorCollector : BaseErrorListener() {
        val errors = mutableListOf<String>()

        override fun syntaxError(
            recognizer: Recognizer<*, *>,
            offendingSymbol: Any?,
            line: Int,
            charPositionInLine: Int,
            msg: String,
            e: RecognitionException?,
        ) {
            errors += "$line:$charPositionInLine $msg"
        }
    }

    @Test
    fun `incomplete member expression reports local errors without consuming boundary`() {
        val source = """
            target("smoke")
                on_load(function(target)
                    import("core.base.json")
                    json.en
                end)
            target_end()
        """.trimIndent()

        val lexer = LuaLexer(CharStreams.fromString(source))
        val parser = LuaParser(CommonTokenStream(lexer))
        val errors = ErrorCollector()
        parser.removeErrorListeners()
        parser.addErrorListener(errors)
        parser.interpreter = LuaParserATNSimulator(
            parser,
            parser.atn,
            parser.interpreter.decisionToDFA,
            parser.interpreter.sharedContextCache,
        )
        parser.errorHandler = LuaParserErrorStrategy()
        parser.start_()

        assertTrue(errors.errors.isNotEmpty())
        assertTrue(
            "Recovery must stop before callback end: ${errors.errors}",
            errors.errors.none { it.contains("target_end") },
        )
    }

    @Test
    fun `valid member assignment keeps normal prediction`() {
        assertTrue(parse("local json = {}\njson.en = 1").isEmpty())
    }

    @Test
    fun `optional attributes remain optional after the first local name`() {
        assertTrue(parse("local a <const>, b = 1, 2").isEmpty())
    }

    @Test
    fun `valid statement continuations keep assignment and call predictions`() {
        mapOf(
            "assignment" to "json.en = 1",
            "empty arguments" to "json.en()",
            "table arguments" to "json.en{}",
            "string arguments" to "json.en\"x\"",
            "method call" to "json.en:m()",
            "method table call" to "json.en:m{}",
        ).forEach { (kind, source) ->
            val errors = parse(source)

            assertTrue("kind=$kind errors=$errors", errors.isEmpty())
        }
    }

    @Test
    fun `incomplete member statement recovers at the next statement or block boundary`() {
        mapOf(
            "end" to "function f()\n    json.en\nend",
            "else" to "if x then\n    json.en\nelse\n    print(1)\nend",
            "elseif" to "if x then\n    json.en\nelseif y then\n    print(1)\nend",
            "until" to "repeat\n    json.en\nuntil x",
            "next statement" to "json.en\nprint(1)",
            "return" to "function f()\n    json.en\n    return\nend",
            "semicolon" to "json.en;\nprint(1)",
        ).forEach { (boundary, source) ->
            val errors = parse(source)
            assertEquals(
                "boundary=$boundary errors=$errors",
                1,
                errors.size,
            )
        }
    }

    @Test
    fun `call result assignment targets keep normal prediction`() {
        mapOf(
            "field target" to "f().x = 1",
            "index target" to "f()[1] = 1",
            "arguments and field" to "f(a).x = 1",
            "two targets" to "f().x, y = 1, 2",
        ).forEach { (kind, source) ->
            val errors = parseWithRecovery(source)
            assertTrue("kind=$kind errors=$errors", errors.isEmpty())
        }
    }

    @Test
    fun `recovery still parses an incomplete parenthesized call`() {
        val source = "plain("
        val lexer = LuaLexer(CharStreams.fromString(source))
        val parser = LuaParser(CommonTokenStream(lexer))
        parser.interpreter = LuaParserATNSimulator(
            parser,
            parser.atn,
            parser.interpreter.decisionToDFA,
            parser.interpreter.sharedContextCache,
        )
        parser.errorHandler = LuaParserErrorStrategy()
        assertTrue(parser.start_().toStringTree(parser).contains("(functioncall"))
    }

    private fun parseWithRecovery(source: String): List<String> {
        val lexer = LuaLexer(CharStreams.fromString(source))
        val parser = LuaParser(CommonTokenStream(lexer))
        val errors = ErrorCollector()
        parser.removeErrorListeners()
        parser.addErrorListener(errors)
        parser.interpreter = LuaParserATNSimulator(
            parser,
            parser.atn,
            parser.interpreter.decisionToDFA,
            parser.interpreter.sharedContextCache,
        )
        parser.errorHandler = LuaParserErrorStrategy()
        parser.start_()
        return errors.errors
    }

    @Test
    fun `incomplete member statement at eof reports its missing statement continuation`() {
        val errors = parse("json.en")

        assertEquals(1, errors.size)
        assertTrue(errors.single().contains("expected '=' or call arguments"))
    }

    private fun parse(source: String): List<String> {
        val lexer = LuaLexer(CharStreams.fromString(source))
        val parser = LuaParser(CommonTokenStream(lexer))
        val errors = ErrorCollector()
        parser.removeErrorListeners()
        parser.addErrorListener(errors)
        parser.errorHandler = LuaParserErrorStrategy()
        parser.start_()
        return errors.errors
    }
}
