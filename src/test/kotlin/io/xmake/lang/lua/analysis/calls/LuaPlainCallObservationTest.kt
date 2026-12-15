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

class LuaPlainCallObservationTest : XMakeTestCase() {

    fun testObservesPlainUnshadowedCall() {
        assertEquals(
            LuaPlainCallObservation.PlainUnshadowed("plain"),
            LuaPlainCallObserver.observe(callNamed("plain(\"value\")", "plain")),
        )
    }

    fun testClassifiesDotColonParenthesizedAndChainedCallsConservatively() {
        listOf(
            "receiver.plain(\"value\")",
            "receiver:plain(\"value\")",
        ).forEach { code ->
            assertEquals(
                code,
                LuaPlainCallObservation.ProvenNonPlainOrShadowed,
                LuaPlainCallObserver.observe(singleCall(code)),
            )
        }

        assertEquals(
            LuaPlainCallObservation.Indeterminate,
            LuaPlainCallObserver.observe(singleCall("(plain)(\"value\")")),
        )

        val chained = calls("plain(\"value\")(true)").maxBy { it.textLength }
        assertEquals(
            LuaPlainCallObservation.ProvenNonPlainOrShadowed,
            LuaPlainCallObserver.observe(chained),
        )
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
                LuaPlainCallObservation.ProvenNonPlainOrShadowed,
                LuaPlainCallObserver.observe(callNamed(code, "plain")),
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
                LuaPlainCallObservation.PlainUnshadowed("plain"),
                LuaPlainCallObserver.observe(callNamed(code, "plain")),
            )
        }
    }

    fun testCallChainBoundaryAndLexicalRecoveryStayIndeterminate() {
        val recoveredCallChain = "plain()."
        assertEquals(
            recoveredCallChain,
            LuaPlainCallObservation.Indeterminate,
            LuaPlainCallObserver.observe(singleCall(recoveredCallChain)),
        )

        assertEquals(
            LuaPlainCallObservation.Indeterminate,
            LuaPlainCallObserver.observe(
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
        assertEquals(LuaPlainCallObservation.Indeterminate, LuaPlainCallObserver.observe(call))
    }

    fun testInvalidatedCallIsIndeterminate() {
        val call = callNamed("plain(\"value\")", "plain")
        WriteCommandAction.runWriteCommandAction(project) { call.delete() }

        assertFalse(call.isValid)
        assertEquals(LuaPlainCallObservation.Indeterminate, LuaPlainCallObserver.observe(call))
    }

    fun testACallWithoutArgumentsOfItsOwnIsIndeterminate() {
        val call = callNamed("plain(\"value\")", "plain")
        val args = requireNotNull(PsiTreeUtil.getChildOfType(call, LuaArgs::class.java))
        WriteCommandAction.runWriteCommandAction(project) { args.delete() }

        assertEquals(LuaPlainCallObservation.Indeterminate, LuaPlainCallObserver.observe(call))
    }

    /** `plain("value").x`: leaves of the call chain after the argument list leave no plain
     *  call to observe. */
    fun testALeafBetweenTheArgumentsAndTheCallEndStaysIndeterminate() {
        val call = singleCall("plain(\"value\").x")

        assertEquals(LuaPlainCallObservation.Indeterminate, LuaPlainCallObserver.observe(call))
    }

    fun testACallWithoutACalleeIsIndeterminate() {
        val call = callNamed("plain(\"value\")", "plain")
        val callee = requireNotNull(call.calledFunction)
        WriteCommandAction.runWriteCommandAction(project) { callee.delete() }

        assertEquals(LuaPlainCallObservation.Indeterminate, LuaPlainCallObserver.observe(call))
    }

    fun testPredicateAcceptsAPlainCalleeAndRejectsAShadowedOne() {
        val plain = callNamed("plain(\"value\")", "plain")
        assertTrue(
            LuaPlainCallPredicate.isPlainUnshadowedNameCall(
                plain,
                requireNotNull(plain.calledFunction),
            ),
        )

        val shadowed = callNamed(
            """
            local plain = function() end
            plain("value")
            """.trimIndent(),
            "plain",
        )
        assertFalse(
            LuaPlainCallPredicate.isPlainUnshadowedNameCall(
                shadowed,
                requireNotNull(shadowed.calledFunction),
            ),
        )
    }

    fun testObserverRequiresReadAccess() {
        val call = callNamed("plain()", "plain")
        val failure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching { LuaPlainCallObserver.observe(call) }.exceptionOrNull() ?: "no failure"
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
                    LuaPlainCallObserver.observe(call)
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
