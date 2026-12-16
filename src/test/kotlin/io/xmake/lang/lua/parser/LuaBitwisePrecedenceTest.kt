package io.xmake.lang.lua.parser

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.parseXMakeLua

/**
 * Lua 5.4 section 3.4.8 precedence (tightest first):
 * ^  unary(not # - ~)  * / // %  + -  ..  << >>  &  ~  |  comparison  and  or
 *
 * The PSI tree mirrors ANTLR nesting: the operator leaf's parent [LuaExpression]
 * is the subexpression in which that operator is the topmost one.
 */
class LuaBitwisePrecedenceTest : XMakeTestCase() {

    fun testBitwiseBindsTighterThanComparison() {
        assertOperatorSpans(
            source = "local x = 1 | 2 == 2",
            operator = "==",
            expected = listOf("1 | 2 == 2"),
        )
        assertOperatorSpans(
            source = "local x = 1 & 2 == 2",
            operator = "==",
            expected = listOf("1 & 2 == 2"),
        )
        assertOperatorSpans(
            source = "local x = 1 | 2 == 2",
            operator = "|",
            expected = listOf("1 | 2"),
        )
    }

    fun testShiftsBindTighterThanXor() {
        assertOperatorSpans(
            source = "local x = 1 ~ 2 << 3",
            operator = "<<",
            expected = listOf("2 << 3"),
        )
        assertOperatorSpans(
            source = "local x = 1 & 2 << 3",
            operator = "<<",
            expected = listOf("2 << 3"),
        )
        assertOperatorSpans(
            source = "local x = 1 | 2 >> 3",
            operator = ">>",
            expected = listOf("2 >> 3"),
        )
    }

    fun testLevelsStayLeftAssociativeWithinEachOperator() {
        assertOperatorSpans(
            source = "local x = 1 | 2 | 3",
            operator = "|",
            expected = listOf("1 | 2", "1 | 2 | 3"),
        )
        assertOperatorSpans(
            source = "local x = 1 & 2 & 3",
            operator = "&",
            expected = listOf("1 & 2", "1 & 2 & 3"),
        )
        assertOperatorSpans(
            source = "local x = 1 << 2 << 3",
            operator = "<<",
            expected = listOf("1 << 2", "1 << 2 << 3"),
        )
    }

    fun testConcatStillBindsTighterThanComparisonAndShifts() {
        assertOperatorSpans(
            source = "local x = 1 .. 2 == 2",
            operator = "==",
            expected = listOf("1 .. 2 == 2"),
        )
        assertOperatorSpans(
            source = "local x = 1 .. 2 << 3",
            operator = "<<",
            expected = listOf("1 .. 2 << 3"),
        )
    }

    fun testUnaryAndBinaryTildeKeepDistinctPrecedence() {
        assertOperatorSpans(
            source = "local x = ~a ^ b ~ c & d | e",
            operator = "~",
            expected = listOf("~a ^ b", "~a ^ b ~ c & d"),
        )
    }

    fun testConcatIsRightAssociativeInsideAShift() {
        assertOperatorSpans(
            source = "local x = a << b .. c .. d",
            operator = "..",
            expected = listOf("b .. c .. d", "c .. d"),
        )
    }

    fun testPowerRemainsRightAssociative() {
        assertOperatorSpans(
            source = "local x = 2 ^ 3 ^ 2",
            operator = "^",
            expected = listOf("2 ^ 3 ^ 2", "3 ^ 2"),
        )
    }

    fun testSnippetsParseWithoutPsiErrors() {
        listOf(
            "local x = 1 | 2 == 2",
            "local x = 1 & 2 ~= 3",
            "local x = 2 << 1 + 1",
            "local x = 8 >> 1 * 2",
            "local x = 3 ~ 2 .. \"\"",
            "local x = 1 | 2 & 3 ~ 4 << 5 >> 6",
        ).forEach { source ->
            val file = parseXMakeLua(source)
            val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
            val descriptions = errors.joinToString("; ") { "'${it.text}' :: ${it.errorDescription}" }
            assertEquals(
                "source=$source errors=[$descriptions]",
                0,
                errors.size,
            )
        }
    }

    /**
     * Returns, in document order, the text of every [LuaExpression] that owns a
     * leaf token matching [operator] — i.e. the span of each binary usage of
     * that operator.
     */
    private fun operatorSpans(file: io.xmake.lang.xmake.language.XMakeFile, operator: String): List<String> =
        PsiTreeUtil.collectElements(file) { it.firstChild == null }
            .filter { it.text == operator }
            .mapNotNull { leaf -> (leaf.parent as? LuaExpression)?.text }
            .toList()

    private fun assertOperatorSpans(
        source: String,
        operator: String,
        expected: List<String>,
    ) {
        val file = parseXMakeLua(source)

        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        assertTrue("source=$source errors=${errors.map { it.errorDescription }}", errors.isEmpty())
        assertEquals(
            "source=$source operator=$operator",
            expected,
            operatorSpans(file, operator),
        )
    }
}
