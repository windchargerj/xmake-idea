package io.xmake.project.toolkit

import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** The detection lane of the toolkit manager: a burst of detect signals drains the pending
 *  projects once. The manager here is a fresh instance, so the state of the application's
 *  own one answers no test. */
class ToolkitManagerDetectionTest : BasePlatformTestCase() {

    fun testABurstOfDetectSignalsDrainsThePendingProjectsOnce() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val manager = ToolkitManager(scope)
        Disposer.register(testRootDisposable) {
            scope.cancel()
            manager.dispose()
        }

        manager.detect(project)
        manager.detect(project)
        manager.detect(project)

        val deadline = System.currentTimeMillis() + 30_000
        while (manager.detectionsRunCount == 0 && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        assertTrue("the burst never drained", manager.detectionsRunCount >= 1)
        // Past the drain, nothing of the burst drains again.
        Thread.sleep(700)
        assertEquals(1, manager.detectionsRunCount)
    }
}
