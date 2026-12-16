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

        val result = parseWithRecovery(source)
        assertEquals(listOf("4:13 expected '=' or call arguments"), result.errors)
        val statements = result.tree.chunk().block().stat()
        assertEquals(3, statements.size)
        assertEquals("target_end()", statements.last().functioncall().text)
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
            "nested index and method" to "f(g(x)):get{1, 2}[keys[i]], t.y = 1, 2",
            "string argument and field" to "f():get'key'.x = 1",
            "call on the result" to "f()(x).y = 1",
            "table call" to "f(){1}[i] = 1",
            "short string call" to "f()'key'.x = 1",
            "quoted string call" to "f()\"key\".x = 1",
            "long string call" to "f()[[key]].x = 1",
            "chained and parenthesized targets" to "f()():get{a=1}.x, (g()).y = 1, 2",
        ).forEach { (kind, source) ->
            val (tree, errors) = parseWithRecovery(source)
            assertTrue("kind=$kind errors=$errors", errors.isEmpty())
            val assignment = tree.chunk().block().stat().single()
            assertEquals(kind, source.substringBefore(" =").replace(" ", ""), assignment.varlist().text)
        }
    }

    @Test
    fun `parentheses inside strings and comments do not end the argument group`() {
        val source = "f(g(')'), -- )\n [[(]]) -- (\n .x = 1"
        val (tree, errors) = parseWithRecovery(source)
        assertTrue(errors.toString(), errors.isEmpty())
        assertEquals("f(g(')'),[[(]]).x", tree.chunk().block().stat().single().varlist().text)
    }

    @Test
    fun `complete chains remain calls and keep the following statement separate`() {
        for (chain in listOf("f().x:y(1)", "f():get{}[i]('k')", "f()'key'.run()", "f()()")) {
            val (tree, errors) = parseWithRecovery("$chain\nnext()")
            assertTrue("$chain $errors", errors.isEmpty())
            assertEquals(listOf(chain, "next()"), tree.chunk().block().stat().map { it.functioncall()?.text })
        }
    }

    @Test
    fun `incomplete suffixes keep the call and its original arguments`() {
        for (suffix in listOf(".", "[", "[key", ":", ":get", ":get(", ".run(", "{", "'key'.")) {
            val source = "f(value)$suffix"
            val (tree, errors) = parseWithRecovery(source)
            assertTrue("$source missing diagnostic", errors.isNotEmpty())
            val call = tree.chunk().block().stat().first().functioncall()
            assertEquals(source, "f", call?.start?.text)
            assertEquals(source, "(value)", call.args().first().text)
        }
    }

    @Test
    fun `an unfinished method keeps its own argument list`() {
        val (tree, errors) = parseWithRecovery("f():get(value,")
        assertTrue(errors.isNotEmpty())
        val call = tree.chunk().block().stat().single().functioncall()
        assertEquals(2, call.args().size)
        assertEquals("value", call.args().last().explist().exp().first().text)
    }

    @Test
    fun `recovery still parses an incomplete parenthesized call`() {
        val (tree, errors) = parseWithRecovery("plain(")
        assertTrue(errors.isNotEmpty())
        val call = tree.chunk().block().stat().single().functioncall()
        assertEquals("plain", call.start.text)
        assertEquals("(", call.args().single().start.text)
    }

    private data class ParseResult(val tree: LuaParser.Start_Context, val errors: List<String>)

    private fun parseWithRecovery(source: String): ParseResult {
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
        return ParseResult(parser.start_(), errors.errors)
    }

    @Test
    fun `nested calls report a single missing parenthesis to parser listeners at eof`() {
        val source = "f(g().run("
        assertEquals(listOf("1:${source.length} Expected ')'"), parse(source))
        assertEquals(1, parseWithRecovery("f(,").errors.size)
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
