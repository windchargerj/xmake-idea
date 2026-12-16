package io.xmake.lang.lua.parser

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.lua.psi.LuaVarargParameter
import io.xmake.lang.xmake.language.ProjectLuaDialect
import io.xmake.lang.xmake.language.luaDialect
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakeEngineCapabilities

/** The parser accepts exactly what the Lua engine of the project compiles: each dialect takes the
 *  constructs its version has and reports the others, and a report that matches no Lua version
 *  is followed as answered. */
class LuaDialectGrammarTest : XMakeTestCase() {

    fun testEachDialectTakesWhatItsLuaVersionHas() {
        for (dialect in LuaDialect.entries) {
            project.luaDialect.loadState(ProjectLuaDialect.State(luaDialect = dialect))
            for ((source, since) in constructs) {
                assertParses(source, dialect.label, dialect.ordinal >= since.ordinal)
            }
        }
    }

    fun testTheProjectParsesAsLua55UntilXmakeReports() {
        assertParses("global x", "Lua 5.5", expected = true)
        assertParses("local function f(a, ...rest) return rest end", "Lua 5.5", expected = true)
    }

    /** An engine with the bitwise operators but without `//` matches no Lua version. */
    fun testAReportMatchingNoLuaVersionIsFollowedAsAnswered() {
        report(integerDivision = false, bitwise = true, attributes = false, gotoAndLabels = true)

        assertParses("local a = 1 & 2 | ~x", "the reported engine", expected = true)
        assertParses("local a = 1 // 2", "the reported engine", expected = false)
        assertParses("local x <const> = 1", "the reported engine", expected = false)
    }

    fun testAnEngineThatReservesGlobalRejectsItAsAName() {
        report(
            integerDivision = true,
            bitwise = true,
            attributes = true,
            gotoAndLabels = true,
            globalDeclarations = true,
            namedVararg = true,
            globalAsName = false,
        )

        assertParses("global x <const> = 1", "an engine reserving global", expected = true)
        assertParses("local global = 1", "an engine reserving global", expected = false)
        assertParses("global = 1", "an engine reserving global", expected = false)
        assertParses("global.x = 1", "an engine reserving global", expected = false)
        assertParses("t.global = 1", "an engine reserving global", expected = false)
        assertParses("f().global = 1", "an engine reserving global", expected = false)
        assertParses("global()", "an engine reserving global", expected = false)
        assertParses("f():global()", "an engine reserving global", expected = false)
        assertParses("::global::", "an engine reserving global", expected = false)
    }

    /** With `global` a name, as in the usual build of Lua 5.5, only `<`, a name, `*` or `function`
     *  after the word makes a declaration. */
    fun testGlobalStaysANameWhereTheEngineKeepsIt() {
        assertParses("global = 1", "Lua 5.5", expected = true)
        assertParses("global.x = 1", "Lua 5.5", expected = true)
        assertParses("global(1)", "Lua 5.5", expected = true)
        assertParses("global().global = 1", "Lua 5.5", expected = true)
        assertParses("local t = {global = 1}", "Lua 5.5", expected = true)
        assertParses("function global() end", "Lua 5.5", expected = true)
        assertParses("global, x = 1, 2", "Lua 5.5", expected = true)
        assertParses("global function t.f() end", "Lua 5.5", expected = false)
    }

    fun testAnEngineWithoutGotoRejectsGotoAndLabels() {
        report(integerDivision = false, bitwise = false, attributes = false, gotoAndLabels = false)

        assertParses("goto skip", "an engine without goto", expected = false)
        assertParses("::skip::", "an engine without goto", expected = false)
    }

    fun testANamedVarargIsOneParameterNode() {
        val file = configureXMakeLua("local function f(a, ...rest) return rest end")

        assertEquals("...rest", PsiTreeUtil.findChildrenOfType(file, LuaVarargParameter::class.java).single().text)
    }

    /** The forms of `global` Lua 5.5 has. */
    fun testTheFormsOfAGlobalDeclarationParse() {
        for (source in listOf("global x", "global x <const> = 1", "global <const> x, y", "global *", "global <const> *")) {
            assertParses(source, "Lua 5.5", expected = true)
        }
    }

    private fun assertParses(source: String, dialect: String, expected: Boolean) {
        val file = configureXMakeLua(source)
        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        if (expected) {
            assertTrue(
                "'$source' must parse as $dialect, got: " +
                    errors.joinToString("; ") { "'${it.text}' :: ${it.errorDescription}" },
                errors.isEmpty(),
            )
        } else {
            assertTrue("'$source' must not parse as $dialect", errors.isNotEmpty())
        }
    }

    /** xmake answers with this engine; the rest of the fixture stays. */
    private fun report(
        integerDivision: Boolean,
        bitwise: Boolean,
        attributes: Boolean,
        gotoAndLabels: Boolean,
        globalDeclarations: Boolean = false,
        namedVararg: Boolean = false,
        globalAsName: Boolean = true,
    ) {
        publishXMakeApis(XMakeApis(engineCapabilities = XMakeEngineCapabilities(
            integerDivision = integerDivision,
            bitwise = bitwise,
            gotoAndLabels = gotoAndLabels,
            attributes = attributes,
            globalDeclarations = globalDeclarations,
            namedVararg = namedVararg,
            globalAsName = globalAsName,
        )))
    }

    /** A construct and the first dialect whose Lua version has it. */
    private val constructs = listOf(
        "local a = 1 / 2" to LuaDialect.LUAJIT,
        "local a = 1 .. 2 .. 3" to LuaDialect.LUAJIT,
        "local a = x ~= y" to LuaDialect.LUAJIT,
        "local a, b = 1, 2" to LuaDialect.LUAJIT,
        "goto skip\n::skip::" to LuaDialect.LUAJIT,
        "local function f(a, ...) return a, ... end" to LuaDialect.LUAJIT,
        "local global = 1" to LuaDialect.LUAJIT,
        "global = 1" to LuaDialect.LUAJIT,
        "global.x = 1" to LuaDialect.LUAJIT,
        "global(1)" to LuaDialect.LUAJIT,
        "t.global = 1" to LuaDialect.LUAJIT,
        "local t = {global = 1}" to LuaDialect.LUAJIT,
        "function global() end" to LuaDialect.LUAJIT,
        "global, x = 1, 2" to LuaDialect.LUAJIT,
        "local a = 1 // 2" to LuaDialect.LUA_5_3,
        "local a = 1 & 2 | 3 ~ 4 << 1 >> 1" to LuaDialect.LUA_5_3,
        "local a = ~x" to LuaDialect.LUA_5_3,
        "local x <const> = 1" to LuaDialect.LUA_5_4,
        "local x <close> = nil" to LuaDialect.LUA_5_4,
        "local x <const>, y = 1, 2" to LuaDialect.LUA_5_4,
        "global x" to LuaDialect.LUA_5_5,
        "global x <const> = 1" to LuaDialect.LUA_5_5,
        "global <const> x" to LuaDialect.LUA_5_5,
        "global function f() end" to LuaDialect.LUA_5_5,
        "global *" to LuaDialect.LUA_5_5,
        "local function f(a, ...rest) return rest end" to LuaDialect.LUA_5_5,
        "local function f(...args) return args end" to LuaDialect.LUA_5_5,
    )
}
