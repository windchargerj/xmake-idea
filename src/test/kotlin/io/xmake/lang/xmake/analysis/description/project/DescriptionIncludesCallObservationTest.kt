package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Computable
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.language.source.FileIdentity
import java.util.concurrent.TimeUnit

class DescriptionIncludesCallObservationTest : XMakeTestCase() {

    fun testObservesOrderedRawArgumentsWithoutResolvingPaths() {
        val file = configureXMakeLua(
            """
            includes("one", {"two", rootdir = name}, dynamic)
            """.trimIndent(),
        )

        val result = DescriptionIncludesCallObserver.observe(
            callNamed(file),
            FileIdentity("description.lua"),
        )

        val observed = requireNotNull(result)
        assertEquals(
            listOf(
                DescriptionIncludesArgumentKnowledge.ExactString("one"),
                DescriptionIncludesArgumentKnowledge.TableLiteral(
                    "{\"two\", rootdir = name}",
                    strings = listOf("two"),
                ),
                DescriptionIncludesArgumentKnowledge.Dynamic("dynamic"),
            ),
            (observed.arguments as DescriptionIncludesArgumentListKnowledge.Complete).arguments,
        )
    }

    fun testTableArgumentReportsItsPositionalStringsOnlyWhenAllAreExact() {
        fun tableOf(text: String): DescriptionIncludesArgumentKnowledge.TableLiteral {
            val file = configureXMakeLua("includes($text)")
            val observed = requireNotNull(
                DescriptionIncludesCallObserver.observe(callNamed(file), FileIdentity("description.lua"))
            )
            val arguments =
                observed.arguments as DescriptionIncludesArgumentListKnowledge.Complete
            return arguments.arguments.single() as DescriptionIncludesArgumentKnowledge.TableLiteral
        }

        assertEquals(listOf("a/b.lua", "c.lua"), tableOf("""{"a/b.lua", "c.lua"}""").strings)
        assertNull("a positional name is no path", tableOf("""{"a.lua", name}""").strings)
        assertNull("a keyed item is not positional", tableOf("""{"a.lua", [1] = "b.lua"}""").strings)
        assertEquals(listOf("a.lua"), tableOf("""{"a.lua", rootdir = name}""").strings)
    }

    fun testStableEmptyCallIsCompleteEmptyArgumentObservation() {
        val file = configureXMakeLua("includes()")

        val result = DescriptionIncludesCallObserver.observe(
            callNamed(file),
            FileIdentity("description.lua"),
        )

        val observed = requireNotNull(result)
        assertEquals(
            DescriptionIncludesArgumentListKnowledge.Complete(emptyList()),
            observed.arguments,
        )
    }

    fun testRecoveryDoesNotBecomeCompleteEmpty() {
        val file = configureXMakeLua("includes(\"one\", ")

        val result = DescriptionIncludesCallObserver.observe(
            callNamed(file),
            FileIdentity("description.lua"),
        )

        val observed = requireNotNull(result)
        assertFalse(
            observed.arguments ==
                DescriptionIncludesArgumentListKnowledge.Complete(emptyList()),
        )
    }

    fun testShadowedAndMemberCallsAreNotObserved() {
        val file = configureXMakeLua(
            """
            local includes = function() end
            includes("shadowed")
            receiver:includes("member")
            other("ignored")
            """.trimIndent(),
        )

        calls(file).forEach { call ->
            assertNull(call.text, DescriptionIncludesCallObserver.observe(call, FileIdentity("description.lua")))
        }
    }

    fun testACallWhoseFileIsGoneIsNotObserved() {
        val file = configureXMakeLua("includes(\"value\")")
        val call = callNamed(file)
        WriteCommandAction.runWriteCommandAction(project) { call.delete() }

        assertNull(DescriptionIncludesCallObserver.observe(call, FileIdentity("description.lua")))
    }

    fun testACallInAFileCopyIsObservedLikeItsOriginal() {
        val file = configureXMakeLua("includes(\"value\")")
        val copy = WriteCommandAction.runWriteCommandAction(
            project,
            Computable<PsiFile> { file.copy() as PsiFile },
        )
        assertTrue(copy.originalFile !== copy)
        val call = requireNotNull(PsiTreeUtil.findChildOfType(copy, LuaFunctionCall::class.java))

        val observed = DescriptionIncludesCallObserver.observe(call, FileIdentity("description.lua"))

        assertEquals(
            DescriptionIncludesArgumentListKnowledge.Complete(
                listOf(DescriptionIncludesArgumentKnowledge.ExactString("value")),
            ),
            requireNotNull(observed).arguments,
        )
    }

    fun testObserverRequiresReadAccessAndPropagatesCancellation() {
        val file = configureXMakeLua("includes(\"value\")")
        val call = callNamed(file)
        val failure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching {
                DescriptionIncludesCallObserver.observe(call, FileIdentity("description.lua"))
            }.exceptionOrNull() ?: "no failure"
        }.get(30, TimeUnit.SECONDS)
        assertTrue(failure is AssertionError)

        val indicator = EmptyProgressIndicator().apply { cancel() }
        var canceled = false
        try {
            ProgressManager.getInstance().runProcess(
                Computable {
                    indicator.cancel()
                    DescriptionIncludesCallObserver.observe(call, FileIdentity("description.lua"))
                },
                indicator,
            )
        } catch (_: ProcessCanceledException) {
            canceled = true
        }
        assertTrue("observer must propagate cancellation", canceled)
    }

    private fun callNamed(file: PsiFile): LuaFunctionCall =
        requireNotNull(calls(file).singleOrNull { it.calleeName == "includes" }) {
            "Expected one call named 'includes'"
        }

    private fun calls(file: PsiFile): List<LuaFunctionCall> =
        PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).toList()
}
