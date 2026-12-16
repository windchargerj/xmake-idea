package io.xmake.lang.lua.parser

import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.parseXMakeLua
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class LuaInvalidExpressionStatementPsiTest : XMakeTestCase() {

    fun testIncompleteExpressionStatementBecomesOneLocalPsiErrorAndPreservesFollowingStatements() {
        val file = parseXMakeLua(
            """
            target("smoke")
                on_load(function(target)
                    import("core.base.json")
                    json.en
                end)
            target_end()
            """.trimIndent()
        )

        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        val error = assertEqualsOne(errors)

        assertEquals("json.en", error.text)
        assertEquals("expected '=' or call arguments", error.errorDescription)
        assertEquals(
            listOf("json", "en"),
            PsiTreeUtil.findChildrenOfType(error, LuaIdentifier::class.java).map { it.text },
        )
        assertTrue(
            PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
                .none { it.text == "json.en" },
        )
        assertTrue(
            PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
                .any { it.text == "target_end()" },
        )
    }

    fun testValidExpressionStatementContinuationsDoNotCreatePsiErrors() {
        listOf(
            "json.en = 1",
            "json.en()",
            "json.en{}",
            "json.en\"x\"",
            "json.en:m()",
            "json.en:m{}",
        ).forEach { source ->
            val file = parseXMakeLua(source)

            assertEquals(
                "source=$source tree=${file.text}",
                0,
                PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).size,
            )
        }
    }

    /** The arguments of a call reached through a name's suffixes belong to that call:
     *  `t.f(x)[i]` indexes the result of `t.f(x)`; it is not `t.f` followed by `(x)[i]`. */
    fun testACallThroughTheSuffixesOfANameIsOneCall() {
        mapOf(
            "local a = t.f(x)[i]" to "t.f(x)",
            "b = t[i](x)[j]" to "t[i](x)",
            "local a = t[k].f(x)(y)[z]" to "t[k].f(x)(y)",
        ).forEach { (source, call) ->
            val file = parseXMakeLua(source)

            assertEquals(
                "source=$source tree=${file.text}",
                0,
                PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).size,
            )
            assertEquals(
                "source=$source",
                listOf(call),
                PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).map { it.text },
            )
        }
    }


    private fun assertEqualsOne(errors: Collection<PsiErrorElement>): PsiErrorElement {
        assertEquals(errors.joinToString("\n") { "${it.text}: ${it.errorDescription}" }, 1, errors.size)
        return errors.single()
    }
}
