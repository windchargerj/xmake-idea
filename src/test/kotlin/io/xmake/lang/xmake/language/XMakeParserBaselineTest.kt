package io.xmake.lang.xmake.language

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaString

class XMakeParserBaselineTest : XMakeTestCase() {

    fun testParsesCoreXMakeLuaSnippetsWithoutPsiErrors() {
        val snippets = mapOf(
            "target and namespace calls" to """
                namespace("tools")
                    target("codegen")
                        set_kind("binary")
                        add_files("src/codegen/*.cpp")
                    target_end()
                namespace_end()
            """,
            "hook callbacks" to """
                target("app")
                    set_kind("binary")
                    before_build(function (target)
                        print(target:name())
                    end)
                    after_build(function (target)
                        os.cp("$(buildir)/app", "$(projectdir)/dist")
                    end)
                target_end()
            """,
            "table import options" to """
                import("core.base.json", { alias = "json", rootdir = os.scriptdir() })
                local manifest = { name = "app", kind = "binary" }
                print(manifest.name)
            """,
            "block comments and strings" to """
                --[[
                target("inside-comment")
                ]]
                local script = "target(\"inside-string\")"
                print(script)
            """
        )

        snippets.forEach { (name, snippet) ->
            val file = configureXMakeLua(snippet.trimIndent())
            val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)

            if (errors.isNotEmpty()) {
                fail(
                    "Expected parser baseline snippet '$name' to have no PSI errors, but found: " +
                        errors.joinToString { it.errorDescription }
                )
            }
        }
    }

    fun testParserRecoveryKeepsFollowingXMakeCallReachable() {
        val file = configureXMakeLua(
            """
            target("broken")
                set_kind(
            target("after-error")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        assertTrue("Recovery baseline should include a localized PSI error", errors.isNotEmpty())

        val identifiers = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
        val recoveredTargetCalls = identifiers
            .filter { it.text == "target" && LuaIdentifierRoles.isFunctionCall(it) }

        assertTrue(
            "Parser should keep later xmake calls reachable after an incomplete statement",
            recoveredTargetCalls.size >= 2
        )
    }

    fun testParserRecoveryKeepsHookCallbackErrorLocalized() {
        val file = configureXMakeLua(
            """
            target("app")
                before_build(function (target)
                    set_kind(
                    print("still-inside-callback")
                end)
                after_build(function (target)
                    print("outside-callback")
                end)
            target_end()
            """.trimIndent()
        )

        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        assertTrue("Recovery should keep the incomplete callback statement as a localized PSI error", errors.isNotEmpty())

        val printCalls = functionCallIdentifiers(file, "print")
        val afterBuildCall = functionCallIdentifiers(file, "after_build").singleOrNull()
        val targetEndCall = functionCallIdentifiers(file, "target_end").singleOrNull()

        assertTrue("Parser should keep print calls reachable as function calls", printCalls.isNotEmpty())
        assertNotNull("Parser should keep after_build reachable as a function call", afterBuildCall)
        assertNotNull("Parser should keep target_end reachable as a function call", targetEndCall)

        afterBuildCall!!
        targetEndCall!!

        val callbackPrint = printCalls.singleOrNull { it.textOffset < afterBuildCall.textOffset }
        assertNotNull("Parser should keep the before_build callback print reachable", callbackPrint)

        val callbackBody = PsiTreeUtil.getParentOfType(callbackPrint, LuaFunctionBody::class.java)
        assertNotNull("Recovered print should remain inside the hook callback function body", callbackBody)
        callbackBody!!

        assertFalse(
            "before_build callback body should not swallow after_build",
            callbackBody.textRange.contains(afterBuildCall.textRange)
        )
        assertFalse(
            "before_build callback body should not swallow target_end",
            callbackBody.textRange.contains(targetEndCall.textRange)
        )
        assertTrue(
            "Recovery error should not cover after_build or target_end",
            errors.none { error ->
                error.textRange.contains(afterBuildCall.textRange) ||
                    error.textRange.contains(targetEndCall.textRange)
            }
        )
    }

    fun testParserRecoveryKeepsIncompleteMemberAccessBoundaryLocalized() {
        val file = configureXMakeLua(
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

        val targetEndCall = functionCallIdentifiers(file, "target_end").singleOrNull()
        assertNotNull("target_end must stay reachable after incomplete member access", targetEndCall)
        targetEndCall!!

        assertTrue(LuaIdentifierRoles.isFunctionCall(targetEndCall))
        assertTrue(
            "Transient member completion errors must not cover target_end",
            errors.none { error -> error.textRange.contains(targetEndCall.textRange) },
        )
    }

    fun testParserRecoversFromUnterminatedStringAndKeepsLaterCallsReachable() {
        val file = configureXMakeLua(
            """
            target("broken")
                add_files("src/*.c
            target("after-error")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        assertTrue("unterminated string should produce a localized error", errors.isNotEmpty())

        val afterErrorTarget = functionCallIdentifiers(file, "target").lastOrNull()
        assertNotNull("later target call must stay reachable", afterErrorTarget)
        val targetEndCall = functionCallIdentifiers(file, "target_end").singleOrNull()
        assertNotNull("target_end must stay reachable after unterminated string", targetEndCall)
    }

    fun testParserRecoversFromHalfTypedDomainInstructions() {
        val file = configureXMakeLua(
            """
            target("broken")
                set_kind(
                add_files(
            target("after-error")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        assertTrue("half instructions should produce localized errors", errors.isNotEmpty())

        val afterErrorTarget = functionCallIdentifiers(file, "target").lastOrNull()
        assertNotNull("later target call must stay reachable after half instructions", afterErrorTarget)
        val afterErrorKind = functionCallIdentifiers(file, "set_kind").lastOrNull()
        assertNotNull("later set_kind call must stay reachable", afterErrorKind)
    }

    fun testParserKeepsUnknownAndMisspelledApiCallsAsPlainCalls() {
        val file = configureXMakeLua(
            """
            target("typo")
                set_kindx("binary")
                add_filez("src/*.c")
            target_end()
            """.trimIndent()
        )

        assertEquals(
            "unknown APIs are user code, not syntax errors",
            0,
            PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).size,
        )
        assertNotNull(functionCallIdentifiers(file, "set_kindx").singleOrNull())
        assertNotNull(functionCallIdentifiers(file, "add_filez").singleOrNull())
    }

    fun testParserKeepsStructuralPairErrorsLocalizedToTheirStatements() {
        val file = configureXMakeLua(
            """
            target_end()
            target("orphan")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        assertEquals(
            "orphan target_end is valid Lua syntax; domain issues are diagnostics, not parse errors",
            0,
            errors.size,
        )
        assertEquals(
            2,
            functionCallIdentifiers(file, "target_end").size,
        )
    }

    fun testParserRecoversFromUnclosedLongBracketAtEof() {
        val file = configureXMakeLua(
            """
            local doc = [[never closed
            """.trimIndent()
        )

        assertEquals(
            "unclosed long bracket is a lexer-recoverable string, not a PSI error",
            0,
            PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).size,
        )
    }

    /** A long comment the file ends before its closer does is still a comment: the code before
     *  it stays reachable and nothing is a parse error. */
    fun testParserKeepsALongCommentWithoutItsCloserAComment() {
        val file = configureXMakeLua(
            """
            target("demo")
            --[[ never closed
            set_kind("binary")
            """.trimIndent()
        )

        assertEquals(0, PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java).size)
        assertEquals(1, functionCallIdentifiers(file, "target").size)
    }

    /** A call written `name[[...]]`, whose argument is a long bracket the file ends before its
     *  closer does, is still a call, and nothing is a parse error: the bad token says what is
     *  wrong. */
    fun testParserKeepsACallWithALongBracketWithoutItsCloserACall() {
        val file = configureXMakeLua("target[[demo")
        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)

        assertEquals(errors.joinToString { it.errorDescription }, 0, errors.size)
        assertEquals(listOf("[[demo"), PsiTreeUtil.findChildrenOfType(file, LuaString::class.java).map { it.text })
    }

    private fun functionCallIdentifiers(root: PsiElement, name: String): List<LuaIdentifier> =
        PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java)
            .filter { it.text == name && LuaIdentifierRoles.isFunctionCall(it) }
}
