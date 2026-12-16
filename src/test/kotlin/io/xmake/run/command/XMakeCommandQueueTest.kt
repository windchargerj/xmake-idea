package io.xmake.run.command

import com.intellij.execution.process.ProcessHandler
import java.io.OutputStream
import junit.framework.TestCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

class XMakeCommandQueueTest : TestCase() {
    // Start every submission up to its first suspension before making assertions.
    private fun CoroutineScope.commandQueue() =
        XMakeCommandQueue(CoroutineScope(coroutineContext + Dispatchers.Unconfined), Dispatchers.Unconfined)

    fun testSuspendedConfigureKeepsBuildTogetherAheadOfReloadAndClean() = runBlocking {
        val queue = commandQueue()
        val events = mutableListOf<String>()
        val configure = TestProcess()
        val build = queue.submit {
            events.add("configure")
            assertEquals(0, configure.awaitCommandExit { fail("unexpected kill") })
            events.add("build")
        }
        val reload = async(start = CoroutineStart.UNDISPATCHED) {
            queue.runExclusive { events.add("reload") }
        }
        val clean = queue.submit { events.add("clean") }
        assertEquals(listOf("configure"), events)
        configure.finish(0)
        build.await()
        reload.await()
        clean.await()
        assertEquals(listOf("configure", "build", "reload", "clean"), events)
    }

    fun testBeforeCanAwaitItsOwnBuildAndOnlyTheLaunchTakesTheLock() = runBlocking {
        val queue = commandQueue()
        val events = mutableListOf<String>()
        val launch = CompletableDeferred<Unit>()
        val debug = queue.submitAfter(
            before = { queue.submit { events.add("build") }.await() },
            task = {
                events.add("launch")
                launch.await()
            },
        )
        val clean = queue.submit { events.add("clean") }
        assertEquals(listOf("build", "launch"), events)
        launch.complete(Unit)
        debug.await()
        clean.await()
        assertEquals(listOf("build", "launch", "clean"), events)
    }

    fun testCancelledWaiterNeverStartsAndDoesNotBlockTheNextOperation() = runBlocking {
        val queue = commandQueue()
        val release = CompletableDeferred<Unit>()
        val build = queue.submit { release.await() }
        val cancelled = queue.submit { fail("cancelled operation started") }
        cancelled.cancelAndJoin()
        val clean = queue.submit { "clean" }
        assertFalse(clean.isCompleted)
        release.complete(Unit)
        build.await()
        assertEquals("clean", clean.await())
    }

    fun testCancellationDuringPreparationSkipsTheLaunch() = runBlocking {
        val queue = commandQueue()
        val preparation = CompletableDeferred<Unit>()
        val debug = queue.submitAfter({ preparation.await() }) { fail("unexpected launch") }
        assertEquals("clean", queue.submit { "clean" }.await())
        debug.cancelAndJoin()
        assertTrue(debug.isCancelled)
        assertEquals("build", queue.submit { "build" }.await())
    }

    fun testCancellationWaitsForProcessTerminationBeforeUnlocking() = runBlocking {
        val queue = commandQueue()
        val process = TestProcess()
        val build = queue.submit { process.awaitCommandExit { process.finish(137) } }
        build.cancel()
        assertTrue(process.stopRequested)
        val clean = queue.submit { "clean" }
        assertFalse(build.isCompleted)
        assertFalse(clean.isCompleted)
        process.finish(130)
        build.join()
        assertTrue(build.isCancelled)
        assertEquals("clean", clean.await())
    }

    fun testNestedOperationsFailImmediatelyButOtherProjectsCanRun() = runBlocking {
        val queue = commandQueue()
        val otherProject = commandQueue()
        queue.runExclusive {
            withContext(Dispatchers.Default) {
                assertTrue(runCatching { queue.runExclusive {} }.exceptionOrNull() is IllegalStateException)
                assertTrue(runCatching { queue.submit {} }.exceptionOrNull() is IllegalStateException)
                assertTrue(runCatching { queue.submitAfter({}, {}) }.exceptionOrNull() is IllegalStateException)
                assertEquals(42, otherProject.runExclusive { 42 })
            }
        }
    }

    fun testFailuresReleaseTheLockAndFailedPreparationSkipsTheTask() = runBlocking {
        supervisorScope {
            val queue = commandQueue()
            val failed = queue.submit { error("build failed") }
            assertEquals("build failed", runCatching { failed.await() }.exceptionOrNull()?.message)
            val debug = queue.submitAfter({ error("prepare failed") }) { fail("unexpected launch") }
            assertEquals("prepare failed", runCatching { debug.await() }.exceptionOrNull()?.message)
            assertEquals("clean", queue.submit { "clean" }.await())
        }
    }

    private class TestProcess : ProcessHandler() {
        var stopRequested = false

        override fun destroyProcessImpl() {
            stopRequested = true
        }

        fun finish(exitCode: Int) = notifyProcessTerminated(exitCode)
        override fun detachProcessImpl() = notifyProcessDetached()
        override fun detachIsDefault() = false
        override fun getProcessInput(): OutputStream? = null
    }
}
