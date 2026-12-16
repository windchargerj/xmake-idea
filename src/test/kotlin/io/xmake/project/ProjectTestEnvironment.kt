package io.xmake.project

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TrustedProjectsTestUtil
import com.intellij.testFramework.createTestOpenProjectOptions
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.project.directory.XMakeProjectDirectoryResolutionService
import io.xmake.project.directory.XMakeProjectDirectoryState
import io.xmake.project.directory.hasXMakeProjectDirectorySource
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitManager
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Start the services under test after configuring the fixture. A project opened
 *  normally already has target listeners and an asynchronous host scan in flight. */
internal object ManualXMakeStartup : LightProjectDescriptor() {
    override fun getOpenProjectOptions() = createTestOpenProjectOptions(runPostStartUpActivities = false)
}

/** Loading registrations alone leaves the application's detected host paths in effect. */
internal fun installLocalToolkit(toolkit: Toolkit, lifetime: Disposable) {
    val scope = CoroutineScope(Dispatchers.Default)
    Disposer.register(lifetime) { scope.cancel() }
    val manager = ToolkitManager(scope)
    manager.loadState(ToolkitManager.State().apply {
        registeredToolkits.add(toolkit)
        defaultToolkitId = toolkit.id
    })
    ApplicationManager.getApplication().registerOrReplaceServiceInstance(
        ToolkitManager::class.java, manager, lifetime,
    )
}

internal fun Project.withInitiallyUntrustedProject(test: () -> Unit) {
    val trusted = TrustedProjects.isProjectTrusted(this)
    TrustedProjectsTestUtil.withTrustedProjectsCheckEnabled {
        try {
            TrustedProjects.setProjectTrusted(this, false)
            check(!TrustedProjects.isProjectTrusted(this)) { "The test project must start untrusted" }
            test()
        } finally {
            TrustedProjects.setProjectTrusted(this, trusted)
        }
    }
}

internal fun Project.awaitInitialDirectoryResolution() {
    val resolution = service<XMakeProjectDirectoryResolutionService>()
    runBlocking { withTimeout(10_000) { resolution.awaitInitialResolution() } }
    // The resolver posts its change to the EDT before completing the initial resolution.
    PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
}

/** Give an unconfigured project its only XMake directory for the duration of the test. */
internal fun Project.withTemporaryXMakeDirectory(directory: File, test: () -> Unit) {
    awaitInitialDirectoryResolution()
    val directories = xmakeProjectDirectories
    val original = directories.state
    check(original == XMakeProjectDirectoryState()) { "Project directories already configured: $original" }
    check(!hasXMakeProjectDirectorySource && !directories.hasDirectorySource()) {
        "The IDE project already has an XMake directory"
    }

    fun replace(state: XMakeProjectDirectoryState, available: Boolean) {
        var announced: Boolean? = null
        val connection = messageBus.connect()
        try {
            // The cached answer changes before the EDT delivers the notification.
            // Both transitions here change availability, so both must be announced.
            connection.subscribe(
                XMakeProjectDirectoryResolutionService.TOPIC,
                XMakeProjectDirectoryResolutionService.Listener { announced = hasXMakeProjectDirectorySource },
            )
            directories.replaceState(state)
            PlatformTestUtil.waitWithEventsDispatching("expected directory availability $available for $directory", {
                announced == available
            }, 30)
        } finally {
            connection.disconnect()
        }
    }

    try {
        replace(XMakeProjectDirectoryState(localDirectory = directory.path), available = true)
        test()
    } finally {
        if (hasXMakeProjectDirectorySource) {
            replace(original, available = false)
        } else {
            // Setup failed before the resolver saw the temporary project.
            directories.replaceState(original)
        }
    }
}
