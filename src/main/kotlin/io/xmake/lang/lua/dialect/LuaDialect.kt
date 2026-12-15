package io.xmake.lang.lua.dialect

/** The constructs a Lua engine compiles. xmake reports its own version in place of the Lua one,
 *  so the parser follows what the engine answered about each of these. */
data class LuaSyntax(
    val integerDivision: Boolean = false,
    val bitwise: Boolean = false,
    val gotoAndLabels: Boolean = false,
    val attributes: Boolean = false,
    val globalDeclarations: Boolean = false,
    val namedVararg: Boolean = false,
    /** Whether `global` is a regular name there, as in the usual build of Lua 5.5 (LUA_COMPAT_GLOBAL):
     *  a declaration then starts only before `<`, a name, `*` or `function`. */
    val globalIsName: Boolean = true,
)

/** The Lua versions xmake was built on, each with what its engine compiles. */
enum class LuaDialect(val syntax: LuaSyntax, val label: String) {
    LUAJIT(LuaSyntax(gotoAndLabels = true), "LuaJIT"),
    LUA_5_3(LuaSyntax(integerDivision = true, bitwise = true, gotoAndLabels = true), "Lua 5.3"),
    LUA_5_4(
        LuaSyntax(integerDivision = true, bitwise = true, gotoAndLabels = true, attributes = true),
        "Lua 5.4",
    ),
    LUA_5_5(
        LuaSyntax(
            integerDivision = true,
            bitwise = true,
            gotoAndLabels = true,
            attributes = true,
            globalDeclarations = true,
            namedVararg = true,
        ),
        "Lua 5.5",
    ),
    ;

    companion object {
        /** The version a report adds up to: the newest one whose constructs the engine all compiles. */
        fun of(syntax: LuaSyntax): LuaDialect = when {
            syntax.globalDeclarations -> LUA_5_5
            syntax.attributes -> LUA_5_4
            syntax.integerDivision -> LUA_5_3
            else -> LUAJIT
        }
    }
}
