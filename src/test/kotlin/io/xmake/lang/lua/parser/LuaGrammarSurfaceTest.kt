package io.xmake.lang.lua.parser

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.parseXMakeLua

/**
 * The Lua surface every dialect of today shares, parsed as the newest Lua the plugin knows
 * until xmake answers. Each case parses a representative snippet and asserts zero PSI errors,
 * plus spot-checks the projected PSI. Failures here mark syntax-surface cells as broken in the
 * validation matrix.
 */
class LuaGrammarSurfaceTest : XMakeTestCase() {

    private fun assertParsesCleanly(name: String, source: String) {
        val file = parseXMakeLua(source.trimIndent())
        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        assertEquals(
            "$name expected no PSI errors, got: " + errors.joinToString("; ") { "'${it.text}' :: ${it.errorDescription}" },
            0,
            errors.size,
        )
    }

    fun testChunkFormsAndComments() {
        assertParsesCleanly(
            "shebang and comments",
            """
            #!/usr/bin/env lua
            -- line comment
            --[=[ long
            comment ]=]
            local ok = true
            """.trimIndent()
        )
    }

    fun testLocalDeclarationsWithAttributes() {
        assertParsesCleanly("const close attribs", "local a <const> = 1\nlocal b <close> = nil\nlocal x, y = 2, 3")
    }

    fun testAssignmentForms() {
        assertParsesCleanly("multiple and swap assignment", "local a, b = 1, 2\na, b = b, a\nt.x, t[1] = 1, 2")
    }

    fun testControlFlow() {
        assertParsesCleanly(
            "if elseif else",
            """
            if a then print(1) elseif b then print(2) else print(3) end
            """.trimIndent()
        )
        assertParsesCleanly("while and repeat", "while a do break end\nrepeat print(1) until b")
        assertParsesCleanly("numeric for", "for i = 1, 10 do end\nfor i = 10, 1, -1 do end")
        assertParsesCleanly("generic for", "for k, v in pairs(t) do end\nfor a, b, c in f, s, var do end")
    }

    fun testFunctionDefinitionsAndVararg() {
        assertParsesCleanly("function forms", """
            function f() end
            local function g(a, b, ...) return a, ... end
            function t.x.y(z) end
            function t:m(a, ...) end
        """)
    }

    fun testFunctionCallsAndSugars() {
        assertParsesCleanly("call arg sugars", """
            f()
            f(1, 2)
            f"str"
            f[[long]]
            f{1, 2}
            t.x.y()
            t:m()
            t:m(1)
            a.b:c().d[1]:e()
            (f or g)()
        """)
    }

    fun testShortStringEscapes() {
        assertParsesCleanly("escapes", """
            local a = "\n\t\\\"\'\65"
            local b = '\x41\x7F'
            local c = "cur\z
                continued"
            local d = "\u{1F600}\u{7F}"
        """)
    }

    fun testLongBracketStringLevels() {
        assertParsesCleanly("long bracket levels", """
            local a = [[plain]]
            local b = [=[has ]] inside]=]
            local c = [==[has ]] and ]=] inside]==]
        """)
    }

    fun testNumberForms() {
        assertParsesCleanly("numbers", """
            local a = 3
            local b = 3.0
            local c = 3.1416e-2
            local d = 0xff
            local e = 0xBEBADA
            local f = 0x0.1E
            local g = 0xA23p-4
            local h = .5
            local i = 1e2
        """)
    }

    fun testGotoAndLabels() {
        assertParsesCleanly("goto forms", """
            for i = 1, 10 do
                if i % 2 == 0 then goto continue end
                ::continue::
            end
            do
                goto finish
            end
            ::finish::
        """)
    }

    fun testTableConstructors() {
        assertParsesCleanly("table forms", """
            local a = {}
            local b = {1, 2, 3}
            local c = {x = 1, ["y"] = 2, [f(1)] = 3, 4, 5}
            local d = { {1}, {a = {b = {c = 1}}} }
            local e = {[1] = "one"}
        """)
    }

    fun testMultipleReturnsAndVarargExpansion() {
        assertParsesCleanly("returns and expansion", """
            local function multi() return 1, 2, 3 end
            local a, b = multi()
            local t = {multi()}
            print(multi())
            f(multi(), 4)
            local all = {...}
            return multi()
        """)
    }

    fun testUnaryAndBinaryOperatorSurface() {
        assertParsesCleanly("operators", """
            local a = -x
            local b = not x
            local c = #t
            local d = ~x
            local e = x ^ 2
            local f = x // y
            local g = x % y
            local h = x .. y .. z
            local i = x << 2
            local j = x >> 1
            local k = x & y | z ~ w
            local l = x == y and x ~= z or x <= w
        """)
    }

    fun testMethodCallChainsProjectFunctionCallNodes() {
        val file = parseXMakeLua("local r = a:b():c()")
        assertEquals(0, PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).size)
        val chain = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single()
        assertEquals("a:b():c()", chain.text)
        assertEquals("b", chain.calleeName)
    }

    fun testLongBracketFirstNewlineIsSkippedInContent() {
        val file = parseXMakeLua("local s = [[\nhello]]")
        assertEquals(0, PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).size)
        val longString = requireNotNull(PsiTreeUtil.findChildrenOfType(file, LuaString::class.java).singleOrNull())
        assertEquals("[[\nhello]]", longString.text)
        assertEquals("hello", LuaStaticStringLiterals.exactUnescapedStaticContentText(longString))
    }

    fun testIdentifierSurfaceSpellings() {
        val file = parseXMakeLua("local _x1 = 1\n_x1 = _x1 + __a_b_2\nprint(_ENV)")
        val identifiers = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).map { it.text }
        assertEquals(listOf("_x1", "_x1", "_x1", "__a_b_2", "print", "_ENV"), identifiers)
    }
}
