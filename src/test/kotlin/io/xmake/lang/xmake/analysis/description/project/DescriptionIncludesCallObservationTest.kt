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

        val result = IncludeCallParser.parse(
            callNamed(file),
            FileIdentity("description.lua"),
        )

        val observed = requireNotNull(result)
        assertEquals(
            listOf(
                IncludeArgument.ExactString("one"),
                IncludeArgument.TableLiteral(
                    "{\"two\", rootdir = name}",
                    positionalPaths = listOf("two"),
                ),
                IncludeArgument.Dynamic("dynamic"),
            ),
            (observed.arguments as IncludeArguments.Complete).values,
        )
    }

    fun testTableArgumentReportsItsPositionalStringsOnlyWhenAllAreExact() {
        fun tableOf(text: String): IncludeArgument.TableLiteral {
            val file = configureXMakeLua("includes($text)")
            val observed = requireNotNull(
                IncludeCallParser.parse(callNamed(file), FileIdentity("description.lua"))
            )
            val arguments =
                observed.arguments as IncludeArguments.Complete
            return arguments.values.single() as IncludeArgument.TableLiteral
        }

        assertEquals(listOf("a/b.lua", "c.lua"), tableOf("""{"a/b.lua", "c.lua"}""").positionalPaths)
        assertNull("a positional name is no path", tableOf("""{"a.lua", name}""").positionalPaths)
        assertNull("a keyed item is not positional", tableOf("""{"a.lua", [1] = "b.lua"}""").positionalPaths)
        assertEquals(listOf("a.lua"), tableOf("""{"a.lua", rootdir = name}""").positionalPaths)
    }

    fun testStableEmptyCallIsCompleteEmptyArgumentObservation() {
        val file = configureXMakeLua("includes()")

        val result = IncludeCallParser.parse(
            callNamed(file),
            FileIdentity("description.lua"),
        )

        val observed = requireNotNull(result)
        assertEquals(
            IncludeArguments.Complete(emptyList()),
            observed.arguments,
        )
    }

    fun testUnfinishedArgumentListIsUnknown() {
        val file = configureXMakeLua("includes(\"one\", ")

        val result = IncludeCallParser.parse(
            callNamed(file),
            FileIdentity("description.lua"),
        )

        val observed = requireNotNull(result)
        assertEquals(IncludeArguments.Unknown, observed.arguments)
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

        val calls = calls(file)
        assertEquals(listOf("includes", "includes", "other"), calls.map { it.calleeName })
        calls.forEach { call ->
            assertNull(call.text, IncludeCallParser.parse(call, FileIdentity("description.lua")))
        }
    }

    fun testACallWhoseFileIsGoneIsNotObserved() {
        val file = configureXMakeLua("includes(\"value\")")
        val call = callNamed(file)
        WriteCommandAction.runWriteCommandAction(project) { call.delete() }

        assertNull(IncludeCallParser.parse(call, FileIdentity("description.lua")))
    }

    fun testACallInAFileCopyIsObservedLikeItsOriginal() {
        val file = configureXMakeLua("includes(\"value\")")
        val copy = WriteCommandAction.runWriteCommandAction(
            project,
            Computable<PsiFile> { file.copy() as PsiFile },
        )
        assertTrue(copy.originalFile !== copy)
        val call = requireNotNull(PsiTreeUtil.findChildOfType(copy, LuaFunctionCall::class.java))

        val observed = IncludeCallParser.parse(call, FileIdentity("description.lua"))

        assertEquals(
            IncludeArguments.Complete(
                listOf(IncludeArgument.ExactString("value")),
            ),
            requireNotNull(observed).arguments,
        )
    }

    fun testObserverRequiresReadAccessAndPropagatesCancellation() {
        val file = configureXMakeLua("includes(\"value\")")
        val call = callNamed(file)
        val failure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching {
                IncludeCallParser.parse(call, FileIdentity("description.lua"))
            }.exceptionOrNull() ?: "no failure"
        }.get(30, TimeUnit.SECONDS)
        assertTrue(failure is AssertionError)

        val indicator = EmptyProgressIndicator().apply { cancel() }
        var canceled = false
        try {
            ProgressManager.getInstance().runProcess(
                Computable {
                    indicator.cancel()
                    IncludeCallParser.parse(call, FileIdentity("description.lua"))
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
