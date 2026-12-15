package io.xmake.run.command

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel

/** The refresh lane of the compile-commands synchronizer: a burst of refresh requests runs
 *  once. The lane here runs on an executor the test pumps, so the burst is guaranteed to be
 *  in the channel before the first answer starts; the project's own service answers no test. */
class XMakeCompileCommandsConflationTest : BasePlatformTestCase() {

    /** A single-thread executor whose tasks run only when the test pumps them. */
    private class PumpedExecutor : Executor {
        private val tasks = ConcurrentLinkedQueue<Runnable>()

        override fun execute(command: Runnable) {
            tasks.add(command)
        }

        fun pump() {
            while (true) {
                val task = tasks.poll() ?: return
                task.run()
            }
        }
    }

    fun testABurstOfRefreshRequestsRunsOnce() {
        val property = TrustedProjects.TRUST_HEADLESS_DISABLED_PROPERTY
        val previous = System.setProperty(property, "false")
        val executor = PumpedExecutor()
        val scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
        try {
            TrustedProjects.setProjectTrusted(project, false)
            val synchronizer = XMakeCompileCommandsSynchronizer(project, scope)
            Disposer.register(testRootDisposable) {
                scope.cancel()
                synchronizer.dispose()
            }

            TrustedProjects.setProjectTrusted(project, true)
            synchronizer.scheduleRefresh()
            synchronizer.scheduleRefresh()
            assertEquals(0, synchronizer.refreshesRunCount)

            executor.pump()
            assertEquals(1, synchronizer.refreshesRunCount)
            executor.pump()
            assertEquals(1, synchronizer.refreshesRunCount)
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
            TrustedProjects.setProjectTrusted(project, true)
            scope.cancel()
        }
    }
}
