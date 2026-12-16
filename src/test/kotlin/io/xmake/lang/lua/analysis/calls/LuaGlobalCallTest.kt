package io.xmake.lang.lua.analysis.calls

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Computable
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import java.util.concurrent.TimeUnit

class LuaGlobalCallTest : XMakeTestCase() {

    fun testObservesPlainUnshadowedCall() {
        assertEquals(
            LuaGlobalCall.Direct("plain"),
            classifyGlobalCall(callNamed("plain(\"value\")", "plain")),
        )
    }

    fun testClassifiesDotColonParenthesizedAndChainedCallsConservatively() {
        listOf(
            "receiver.plain(\"value\")",
            "receiver:plain(\"value\")",
        ).forEach { code ->
            assertEquals(
                code,
                LuaGlobalCall.Excluded,
                classifyGlobalCall(singleCall(code)),
            )
        }

        assertEquals(
            LuaGlobalCall.Unknown,
            classifyGlobalCall(singleCall("(plain)(\"value\")")),
        )

        val chained = calls("plain(\"value\")(true)").maxBy { it.textLength }
        assertEquals(
            LuaGlobalCall.Excluded,
            classifyGlobalCall(chained),
        )
    }

    fun testNestedCallsDoNotMakeTheOuterCallAChain() {
        assertEquals(LuaGlobalCall.Direct("plain"), classifyGlobalCall(callNamed("plain{g(x)}", "plain")))
        assertEquals(LuaGlobalCall.Direct("plain"), classifyGlobalCall(singleCall("plain -- comment\n (x)")))
        val indexed = calls("plain[g(x)](y)").single { it.text == "plain[g(x)](y)" }
        assertEquals(LuaGlobalCall.Excluded, classifyGlobalCall(indexed))
    }

    fun testProvesLocalFunctionValueAndParameterShadows() {
        listOf(
            """
            local function plain() end
            plain("value")
            """.trimIndent(),
            """
            local plain = function() end
            plain("value")
            """.trimIndent(),
            """
            local function wrapper(plain)
                plain("value")
            end
            """.trimIndent(),
        ).forEach { code ->
            assertEquals(
                LuaGlobalCall.Excluded,
                classifyGlobalCall(callNamed(code, "plain")),
            )
        }
    }

    fun testArgumentRecoveryDoesNotMakeCertainPlainTargetIndeterminate() {
        listOf(
            "plain(",
            "plain(\"value\",",
            "plain(,",
        ).forEach { code ->
            assertEquals(
                code,
                LuaGlobalCall.Direct("plain"),
                classifyGlobalCall(callNamed(code, "plain")),
            )
        }
    }

    fun testSplitArgumentRecoveryFromAnIncompleteMemberCallStaysPlain() {
        val call = callNamed(
            """
            on_load(function (target)
                target:na
            end)
            """.trimIndent(),
            "on_load",
        )

        assertEquals(LuaGlobalCall.Direct("on_load"), classifyGlobalCall(call))
    }

    fun testCallChainBoundaryAndLexicalRecoveryStayIndeterminate() {
        val recoveredCallChain = "plain()."
        assertEquals(
            recoveredCallChain,
            LuaGlobalCall.Unknown,
            classifyGlobalCall(singleCall(recoveredCallChain)),
        )

        assertEquals(
            LuaGlobalCall.Unknown,
            classifyGlobalCall(
                callNamed(
                    """
                    local = value
                    plain("value")
                    """.trimIndent(),
                    "plain",
                ),
            ),
        )
    }

    fun testRecoveredVisibleParameterDoesNotBecomeProvenShadowEvidence() {
        val call = callNamed(
            """
            on_load(function (target
                target()
            end)
            """.trimIndent(),
            "target",
        )
        val callee = requireNotNull(call.calledFunction)
        val errors = PsiTreeUtil.findChildrenOfType(call.containingFile, PsiErrorElement::class.java)

        assertTrue(errors.any { it.textOffset < callee.textOffset })
        assertTrue(
            LuaLexicalNameResolver.hasVisibleLexicalDeclaration(
                place = callee,
                name = "target",
                beforeOffset = callee.textOffset,
            ),
        )
        assertEquals(LuaGlobalCall.Unknown, classifyGlobalCall(call))
    }

    fun testInvalidatedCallIsIndeterminate() {
        val call = callNamed("plain(\"value\")", "plain")
        WriteCommandAction.runWriteCommandAction(project) { call.delete() }

        assertFalse(call.isValid)
        assertEquals(LuaGlobalCall.Unknown, classifyGlobalCall(call))
    }

    fun testACallWithoutArgumentsOfItsOwnIsIndeterminate() {
        val call = callNamed("plain(\"value\")", "plain")
        val args = requireNotNull(PsiTreeUtil.getChildOfType(call, LuaArgs::class.java))
        WriteCommandAction.runWriteCommandAction(project) { args.delete() }

        assertEquals(LuaGlobalCall.Unknown, classifyGlobalCall(call))
    }

    /** `plain("value").x`: leaves of the call chain after the argument list leave no plain
     *  call to observe. */
    fun testALeafBetweenTheArgumentsAndTheCallEndStaysIndeterminate() {
        val call = singleCall("plain(\"value\").x")

        assertEquals(LuaGlobalCall.Unknown, classifyGlobalCall(call))
    }

    fun testACallWithoutACalleeIsIndeterminate() {
        val call = callNamed("plain(\"value\")", "plain")
        val callee = requireNotNull(call.calledFunction)
        WriteCommandAction.runWriteCommandAction(project) { callee.delete() }

        assertEquals(LuaGlobalCall.Unknown, classifyGlobalCall(call))
    }

    fun testPredicateAcceptsAPlainCalleeAndRejectsAShadowedOne() {
        val plain = callNamed("plain(\"value\")", "plain")
        requireNotNull(plain.calledFunction)
        assertTrue(plain.isDirectGlobalCall())

        val shadowed = callNamed(
            """
            local plain = function() end
            plain("value")
            """.trimIndent(),
            "plain",
        )
        requireNotNull(shadowed.calledFunction)
        assertFalse(shadowed.isDirectGlobalCall())
    }

    fun testObserverRequiresReadAccess() {
        val call = callNamed("plain()", "plain")
        val failure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching { classifyGlobalCall(call) }.exceptionOrNull() ?: "no failure"
        }.get(30, TimeUnit.SECONDS)

        assertNotNull(failure)
        assertTrue(failure.toString(), failure is AssertionError)
    }

    fun testCancellationPropagates() {
        val call = callNamed("plain()", "plain")
        val indicator = EmptyProgressIndicator().apply { cancel() }
        var canceled = false
        try {
            ProgressManager.getInstance().runProcess(
                Computable {
                    indicator.cancel()
                    classifyGlobalCall(call)
                },
                indicator,
            )
        } catch (_: ProcessCanceledException) {
            canceled = true
        }

        assertTrue("observer must propagate cancellation", canceled)
    }

    private fun callNamed(code: String, name: String): LuaFunctionCall =
        requireNotNull(calls(code).singleOrNull { it.calleeName == name }) {
            "Expected one call named '$name' for: $code"
        }

    private fun singleCall(code: String): LuaFunctionCall =
        requireNotNull(calls(code).singleOrNull()) { "Expected one call for: $code" }

    private fun calls(code: String): Collection<LuaFunctionCall> =
        PsiTreeUtil.findChildrenOfType(configureXMakeLua(code), LuaFunctionCall::class.java)
}
