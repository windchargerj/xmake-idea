package io.xmake.lang.lua.parser

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaStatement

class LuaCallRecoveryPsiTest : XMakeTestCase() {
    fun testCommentBeforeClosingParenKeepsTheCallComplete() {
        val file = configureXMakeLua("f( -- comment\n)\nafter()")
        assertEmpty(PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java))
        val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
        assertEquals(listOf("f( -- comment\n)", "after()"), calls.map { it.text })
    }

    fun testUnfinishedLocalCallKeepsItsArgumentsAndReportsOneMissingParen() {
        for (tail in listOf("", " -- unfinished\n", "'value'")) {
            val file = configureXMakeLua("local function f() end\nf($tail")
            val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
            assertEquals(tail, "Expected ')'", error.errorDescription)
            assertTrue(tail, error.textRange.isEmpty)
            assertEquals(tail, file.text.substringBefore(" --").length, error.textOffset)
            val call = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).first()
            assertEquals("f", call.calleeName)
            assertNotNull(call.firstArgumentList)
        }
    }

    fun testUnfinishedMemberCallAtFileStartKeepsItsArgumentList() {
        for (source in listOf("k.l(", "k[1].l(", "k:l(")) {
            val file = configureXMakeLua(source)
            val call = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single()
            assertEquals(source, call.text)
            assertEquals("l", call.calleeName)
            val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
            assertEquals("Expected ')'", error.errorDescription)
            assertEquals(source.length, error.textOffset)
            assertTrue(PsiTreeUtil.isAncestor(call.firstArgumentList, error, true))
        }
    }

    fun testUnfinishedNestedCallStaysAnArgumentWithOneErrorAtTheInnerParen() {
        for ((nested, name) in mapOf("nested(" to "nested", "k.l(" to "l", "k[indices[1]].l(" to "l", "k:l(" to "l")) {
            val file = configureXMakeLua("local function f() end\nf($nested")
            val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            val outer = calls.single { it.calleeName == "f" }
            val inner = calls.single { it.text == nested }
            assertEquals(name, inner.calleeName)
            assertTrue(nested, PsiTreeUtil.isAncestor(outer.arguments.single(), inner, true))

            val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
            assertEquals("Expected ')'", error.errorDescription)
            assertTrue(error.textRange.isEmpty)
            assertEquals(file.textLength, error.textOffset)
            assertTrue(nested, PsiTreeUtil.isAncestor(inner.firstArgumentList, error, true))
        }
    }

    fun testUnfinishedCallChainKeepsTheErrorOnItsLastArgumentList() {
        for ((source, groups) in mapOf(
            "f(g().run(" to listOf("()", "("),
            "g(f()(a).next(" to listOf("()", "(a)", "("),
            "g(f()(" to listOf("()", "("),
            "f(nested()('abc'" to listOf("()", "('abc'"),
        )) {
            val file = configureXMakeLua(source)
            val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            val outer = calls.single { it.text == source }
            val inner = calls.single { it.text == source.substringAfter('(') }
            assertTrue(source, PsiTreeUtil.isAncestor(outer.arguments.single(), inner, true))
            assertEquals(source, groups, inner.argumentLists.map { it.text })
            val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
            assertEquals(source, "Expected ')'", error.errorDescription)
            assertEquals(source, source.length, error.textOffset)
            assertTrue(source, PsiTreeUtil.isAncestor(inner.argumentLists.last(), error, true))
        }
    }

    fun testLeadingCommaOnlyMarksTheComma() {
        for (source in listOf("f(,", "f(,)")) {
            val file = configureXMakeLua(source)
            val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
            assertEquals(",", error.text)
            assertEquals("Expected an argument before ','", error.errorDescription)
            assertEquals(source, PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single().text)
        }
    }

    fun testMissingArgumentAfterCommaTakesPriorityOverMissingParen() {
        for (source in listOf("f(1,", "f(1,)", "f(1, -- tmp\n)", "do f(1, end")) {
            val file = configureXMakeLua(source)
            val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
            assertEquals(source, "Expected an argument after ','", error.errorDescription)
            assertEquals(source, source.indexOf(',') + 1, error.textOffset)
            assertTrue(source, error.textRange.isEmpty)
            val call = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single()
            assertEquals(listOf("1"), call.arguments.map { it.text })
            if (source.endsWith(')')) assertEquals(source, call.text)
        }
    }

    fun testClosingParenAfterMissingArgumentKeepsTheNextCallSeparate() {
        val file = configureXMakeLua("f(1,)\nf(1,name)")
        val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
        assertEquals(listOf("f(1,)", "f(1,name)"), calls.map { it.text })
        assertEquals(listOf("1", "name"), calls.last().arguments.map { it.text })
        val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
        assertTrue(PsiTreeUtil.isAncestor(calls.first(), error, true))
    }

    fun testMissingParenDoesNotConsumeTheFollowingDeclarationOrBlockEnd() {
        val file = configureXMakeLua(
            """
            do
                unfinished(
                local value = 1
                use(
            end
            after()
            """.trimIndent(),
        )
        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        assertEquals(listOf("Expected ')'", "Expected ')'"), errors.map { it.errorDescription })
        assertTrue(errors.all { it.textRange.isEmpty })
        val statements = PsiTreeUtil.findChildrenOfType(file, LuaStatement::class.java)
        assertEquals(
            listOf("unfinished(", "local value = 1", "use(", "after()"),
            statements.drop(1).map { it.text },
        )
        assertEquals("end", statements.first().lastChild.text)
    }

    fun testMissingParenAfterArgumentPreservesBlockEndAndNextDeclaration() {
        val block = configureXMakeLua("do k.l(1 end")
        val statements = PsiTreeUtil.findChildrenOfType(block, LuaStatement::class.java)
        assertEquals("end", statements.first().lastChild.text)
        assertEquals("k.l(1", statements.last().text)
        assertEquals("Expected ')'", PsiTreeUtil.findChildrenOfType(block, PsiErrorElement::class.java).single().errorDescription)

        val file = configureXMakeLua("f(g(1\nlocal x=1")
        assertEquals(
            listOf("f(g(1", "local x=1"),
            PsiTreeUtil.findChildrenOfType(file, LuaStatement::class.java).map { it.text },
        )
        val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
        assertEquals("Expected ')'", error.errorDescription)
        assertEquals("f(g(1".length, error.textOffset)
    }

    fun testArgumentAfterCommaCanContinueOnTheNextLineButCannotConsumeALocalDeclaration() {
        val complete = configureXMakeLua("f(1,\nname)")
        assertEmpty(PsiTreeUtil.findChildrenOfType(complete, PsiErrorElement::class.java))
        val call = PsiTreeUtil.findChildrenOfType(complete, LuaFunctionCall::class.java).single()
        assertEquals(listOf("1", "name"), call.arguments.map { it.text })

        val file = configureXMakeLua("g(f('x',\nlocal x=1\nuse(x)")
        val statements = PsiTreeUtil.findChildrenOfType(file, LuaStatement::class.java)
        assertEquals(listOf("g(f('x',", "local x=1", "use(x)"), statements.map { it.text.trimEnd() })
        val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
        assertEquals("Expected an argument after ','", error.errorDescription)
        assertTrue(error.textOffset in "g(f('x',".length until file.text.indexOf("local"))
        assertTrue(error.textRange.isEmpty)
    }

    fun testStrayTokenBeforeClosingParenKeepsTheFollowingDeclarationAndCall() {
        val cases = mapOf("f(x.)" to ".", "f(1 x)" to "x", "f(1 ;)" to ";", "f(1 break)" to "break", "f(1,if)" to "if")
        for ((source, stray) in cases) {
            val file = configureXMakeLua("$source\nlocal nextValue = 1\nuse(nextValue)")
            val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
            assertEquals(source, stray, error.text)
            val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            assertEquals(listOf(source, "use(nextValue)"), calls.map { it.text })
            assertEquals(")", calls.first().firstArgumentList?.lastChild?.text)
            val statements = PsiTreeUtil.findChildrenOfType(file, LuaStatement::class.java)
            assertEquals(listOf(source, "local nextValue = 1", "use(nextValue)"), statements.map { it.text })
        }
    }

    fun testUnclosedCallInsideCallbackLeavesTheOuterClosingParenIntact() {
        val file = configureXMakeLua("outer(function() inner( end)\nafter()")
        val error = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).single()
        assertEquals("Expected ')'", error.errorDescription)
        val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
        assertEquals(listOf("outer(function() inner( end)", "inner(", "after()"), calls.map { it.text })
    }
}
