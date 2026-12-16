/*!A Xmake integration in IntelliJ IDEA/Clion
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Copyright (C) 2015-present, Xmake Open Source Community.
 *
 * @author      ruki
 * @file        ToolkitManager.kt
 *
 */
package io.xmake.project.toolkit

import com.intellij.execution.wsl.WSLUtil
import com.intellij.execution.wsl.WslDistributionManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.serviceOrNull
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.util.xmlb.annotations.XCollection
import io.xmake.project.toolkit.ToolkitHostType.LOCAL
import io.xmake.project.toolkit.ToolkitHostType.SSH
import io.xmake.project.toolkit.ToolkitHostType.WSL
import io.xmake.utils.extension.ToolkitHostExtension
import io.xmake.utils.runCancellable
import io.xmake.utils.runLatestAfterCurrent
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.jetbrains.annotations.TestOnly

/** Application-level toolkit registrations, resolved against a project's hosts. */
@Service(Service.Level.APP)
@State(name = "toolkits", storages = [Storage("xmakeToolkits.xml")])
class ToolkitManager(scope: CoroutineScope) :
    PersistentStateComponent<ToolkitManager.State>,
    Disposable {

    /** Persisted XML shape of toolkit registrations. */
    class State {
        @XCollection(propertyElementName = "registeredToolKits")
        val registeredToolkits = mutableSetOf<Toolkit>()

        var defaultToolkitId: String? = null

        /** Compatibility inputs for options persisted by older plugin versions. */
        var lastSelectedToolkitId: String? = null

        var preferredToolkitId: String? = null
    }

    private val stateLock = Any()
    private val registry = ToolkitRegistry()
    private val detector = ToolkitDetector()

    // A host scan can supply a WSL path mapping even if no executable was found or changed.
    private val discoveredWslHosts = MutableStateFlow<List<ToolkitHost>?>(null)
    internal val wslHostsById = discoveredWslHosts.map { hosts ->
        // The IDE may have already loaded distributions before our first scan.
        val known = hosts ?: ApplicationManager.getApplication().getServiceIfCreated(WslDistributionManager::class.java)
            ?.lastInstalledDistributions.orEmpty().map(ToolkitHost::wsl)
        known.associateBy(ToolkitHost::id)
    }

    private val pendingDetectionProjects = LinkedHashSet<Project?>()
    private val pendingDetectionLock = Any()
    private val detectionsRun = AtomicInteger()

    /** The detection lane: a burst of signals drains the pending projects once. */
    private val detections = scope.runLatestAfterCurrent<Unit> { _ ->
        detectionsRun.incrementAndGet()
        val projects = synchronized(pendingDetectionLock) {
            pendingDetectionProjects.toList().also { pendingDetectionProjects.clear() }
        }
        projects.forEach { project -> runDetection(project) }
    }

    override fun dispose() {
        detections.cancel()
    }

    internal var defaultToolkitId: String?
        get() = synchronized(stateLock) { registry.defaultToolkitId }
        set(value) {
            synchronized(stateLock) { registry.defaultToolkitId = value }
        }

    /** Registered installations come first, followed by discoveries at other locations. */
    fun toolkits(project: Project? = null): List<Toolkit> {
        val (registered, detected) = synchronized(stateLock) { registry.toolkits to DetectedToolkits(detector) }
        val types = registered.mapTo(mutableSetOf()) { it.host.type }
        detected.toolkits.mapTo(types) { it.host.type }
        if (types.isEmpty()) return emptyList()
        val hosts = hostsFor(project, types)
        return buildList<Toolkit> {
            registered.mapTo(this) { detected.resolve(it, hosts) }
            for (toolkit in detected.toolkits) {
                val known = hosts[toolkit.host.type]
                if (known == null || known.any { it.id == toolkit.host.id }) add(toolkit)
            }
        }.distinctBy(Toolkit::location)
    }

    fun registeredToolkits(project: Project? = null): List<Toolkit> {
        val (registered, detected) = synchronized(stateLock) {
            val registered = registry.toolkits
            if (registered.isEmpty()) return emptyList()
            registered to DetectedToolkits(detector)
        }
        val hosts = hostsFor(project, registered.mapTo(mutableSetOf()) { it.host.type })
        return registered.map { detected.resolve(it, hosts) }.distinctBy(Toolkit::location)
    }

    fun registeredToolkit(id: String, project: Project? = null): Toolkit? {
        val toolkit = synchronized(stateLock) { registry.find(id) } ?: return null
        val hosts = hostsFor(project, listOf(toolkit.host.type))
        return synchronized(stateLock) { DetectedToolkits(detector) }.resolve(toolkit, hosts)
    }

    /** Quick start can run only local installations, including ones not yet registered. */
    fun defaultRunnableToolkit(project: Project? = null): Toolkit {
        val (registered, detected) = synchronized(stateLock) {
            registry.toolkits.filterNot(Toolkit::requiresBackend) to DetectedToolkits(detector)
        }
        val hosts = hostsFor(project, listOf(LOCAL))
        val local = registered.map { detected.resolve(it, hosts) }
        val preferred = defaultToolkitId
        return local.firstOrNull { it.id == preferred && it.isAvailable }
            ?: local.firstOrNull(Toolkit::isAvailable)
            ?: detected.toolkits.firstOrNull { !it.requiresBackend && it.isAvailable }
            ?: PATH_FALLBACK_TOOLKIT
    }

    /** For an explicit selection, check the project's actual hosts. */
    fun defaultRegisteredToolkit(project: Project? = null): Toolkit? =
        registeredToolkits(project).preferredRegistration(defaultToolkitId, Toolkit::isAvailable)

    // Profile state loads inside service initialization. Discovering hosts here can pump
    // the EDT and re-enter the same service. An unprobed registration keeps its priority.
    internal fun initialProfileToolkitId(): String? = synchronized(stateLock) {
        registry.preferredForProfile(detector)?.id
    }

    /** Persisted identities only. Reading profile state must not resolve project hosts. */
    internal fun registrationsById(): Map<String, Toolkit> =
        synchronized(stateLock) { registry.toolkits.associateBy(Toolkit::id) }

    fun isRegistered(id: String): Boolean = synchronized(stateLock) { registry.find(id) != null }

    /** Registers a detected installation, or returns the registration on the same location. */
    fun register(id: String, project: Project? = null): Toolkit? {
        val type = synchronized(stateLock) {
            registry.find(id)?.host?.type ?: detector.toolkits.firstOrNull { it.id == id }?.host?.type
        } ?: return null
        val hosts = hostsFor(project, listOf(type))
        var changed = false
        val registered = synchronized(stateLock) {
            registry.find(id)?.let { return@synchronized it }
            val detected = detector.toolkits.firstOrNull { it.id == id && it.host.type == type } ?: return null
            val host = findToolkitHost(hosts, detected) ?: return null
            val existing = registry.toolkits.firstOrNull { toolkit ->
                toolkit.path == detected.path && toolkit.host.type == type &&
                        findToolkitHost(hosts, toolkit)?.id == host.id
            }
            existing ?: registry.register(detected.copy(host = host)).also { changed = true }
        }

        if (changed) publishToolkitsChanged()
        return synchronized(stateLock) { DetectedToolkits(detector) }.resolve(registered, hosts)
    }

    fun unregister(id: String) {
        if (synchronized(stateLock) { registry.unregister(id) } == null) return
        publishToolkitsChanged()
    }

    fun detect(project: Project? = null) {
        if (project?.isDisposed == true) return
        synchronized(pendingDetectionLock) { pendingDetectionProjects.add(project) }
        detections(Unit)
    }

    /** For tests: how often the detection lane drained the pending projects. */
    @get:TestOnly
    internal val detectionsRunCount: Int
        get() = detectionsRun.get()

    override fun getState(): State = synchronized(stateLock) { registry.toState() }

    override fun loadState(state: State) {
        val migrated = migrateLegacyState(state)
        val kept = synchronized(stateLock) { registry.replaceState(migrated) }
        if (kept.size != migrated.registeredToolkits.size) {
            Log.warn(
                "Discarded ${migrated.registeredToolkits.size - kept.size} duplicate " +
                        "toolkit registrations at the same location",
            )
        }
    }

    private fun migrateLegacyState(state: State): State {
        val migrated = State()
        state.registeredToolkits.mapTo(migrated.registeredToolkits) { toolkit ->
            val backendId = when (toolkit.host.type) {
                LOCAL -> null
                SSH -> {
                    val persisted = toolkit.host.backendId ?: toolkit.host.migratedBackendId
                    if (persisted == null) {
                        ToolkitHost.parseSshEndpoint(toolkit.name)
                    } else {
                        ToolkitHost.parseSshEndpoint(persisted) ?: persisted
                    }
                }
                WSL -> toolkit.host.migratedBackendId
            }
            toolkit.copy(host = ToolkitHost(toolkit.host.type, backendId))
        }
        migrated.defaultToolkitId = state.defaultToolkitId
            ?: state.lastSelectedToolkitId
            ?: state.preferredToolkitId
        return migrated
    }

    private suspend fun runDetection(project: Project?) {
        try {
            val effectiveProject = project?.takeUnless(Project::isDisposed)
            val hosts = withContext(Dispatchers.IO) { hostsFor(effectiveProject) }
            hosts[WSL]?.let { discoveredWslHosts.value = it }
            val normalized = synchronized(stateLock) { normalizeSshRegistrations(hosts) }
            if (normalized) publishToolkitsChanged()
            detector.detect(hosts.values.flatten(), effectiveProject).collect { result ->
                if (synchronized(stateLock) { detector.apply(result) }) publishToolkitsChanged()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.error("Failed to detect XMake toolkits", error)
        }
    }

    /** The hosts visible to [project]. A missing type key means the provider read failed for
     *  that type: callers keep that type's existing detection results and registered hosts and
     *  availability; an empty list means the type genuinely has no hosts. */
    private fun hostsFor(
        project: Project?,
        types: Collection<ToolkitHostType> = ToolkitHostType.entries,
    ): Map<ToolkitHostType, List<ToolkitHost>> {
        val effectiveProject = project?.takeUnless(Project::isDisposed)
        return buildMap {
            if (LOCAL in types) put(LOCAL, listOf(ToolkitHost(LOCAL)))
            if (WSL in types && WSLUtil.isSystemCompatible()) {
                runCancellable {
                    WslDistributionManager.getInstance().installedDistributions
                        .map { distribution -> ToolkitHost.wsl(distribution) }
                        .distinctBy(ToolkitHost::id)
                }.onSuccess { put(WSL, it) }
                    .onFailure { Log.warn("Failed to read WSL distributions", it) }
            } else if (WSL in types) {
                put(WSL, emptyList())
            }

            if (SSH !in types) return@buildMap
            val ssh = ToolkitHostExtension.forHostType(SSH)
            if (ssh == null) {
                put(SSH, emptyList())
            } else {
                runCancellable { ssh.getHosts(effectiveProject).distinctBy(ToolkitHost::id) }
                    .onSuccess { put(SSH, it) }
                    .onFailure { Log.warn("Failed to read SSH hosts", it) }
            }
        }
    }

    /** Rewrites registrations that still carry an SSH configuration id or legacy name. Detection
     *  is a command with a project context, so this migration stays off the read path. */
    private fun normalizeSshRegistrations(hosts: Map<ToolkitHostType, List<ToolkitHost>>): Boolean {
        var changed = false
        registry.toolkits.forEach { toolkit ->
            if (toolkit.host.type != SSH) return@forEach
            val host = findToolkitHost(hosts, toolkit) ?: return@forEach
            if (host.backendId == null || toolkit.host.backendId == host.backendId) return@forEach
            val location = Toolkit.Location(host.id, toolkit.path)
            if (registry.toolkits.any { registered -> registered.id != toolkit.id && registered.location == location }) {
                return@forEach
            }
            if (registry.updateHost(toolkit.id, host) != null) changed = true
        }
        return changed
    }

    private fun publishToolkitsChanged() {
        val application = ApplicationManager.getApplication() ?: return
        if (application.isDisposed) return
        application.messageBus.syncPublisher(ToolkitListener.TOPIC).toolkitsChanged()
    }

    companion object {
        private val Log = logger<ToolkitManager>()

        private val PATH_FALLBACK_TOOLKIT = Toolkit(path = "xmake")

        fun getInstance(): ToolkitManager =
            serviceOrNull() ?: error("Failed to get ToolkitManager")
    }
}

/** One scan snapshot. A failed version probe overrides a path hit. An empty scan rules
 *  out the host's registrations, while an unprobed path on an unscanned host is unknown. */
private class DetectedToolkits(detector: ToolkitDetector) {
    val toolkits = detector.toolkits
    private val byLocation = toolkits.associateBy(Toolkit::location)
    private val paths = detector.detectedPaths

    fun availableAt(location: Toolkit.Location): Boolean? =
        byLocation[location]?.isAvailable ?: paths[location.hostId]?.contains(location.path)

    fun resolve(toolkit: Toolkit, hosts: Map<ToolkitHostType, List<ToolkitHost>>): Toolkit {
        val host = findToolkitHost(hosts, toolkit)
        val location = Toolkit.Location(host?.id ?: toolkit.host.id, toolkit.path)
        val available = when {
            host != null -> availableAt(location) ?: true
            toolkit.host.type !in hosts -> byLocation[location]?.isAvailable ?: toolkit.isAvailable
            else -> false
        }
        return (byLocation[location] ?: toolkit).copy(
            id = toolkit.id,
            host = host ?: toolkit.host,
            isRegistered = true,
            isAvailable = available,
        )
    }
}

/** Selects from registrations using only completed detection results, including empty host scans. */
internal fun ToolkitRegistry.preferredForProfile(detector: ToolkitDetector): Toolkit? {
    val registered = toolkits
    if (registered.isEmpty()) return null
    val detected = DetectedToolkits(detector)
    return registered.preferredRegistration(defaultToolkitId) { toolkit ->
        if (toolkit.host.type == WSL && !WSLUtil.isSystemCompatible()) return@preferredRegistration false
        detected.availableAt(toolkit.location) ?: true
    }
}

private inline fun List<Toolkit>.preferredRegistration(defaultId: String?, available: (Toolkit) -> Boolean): Toolkit? =
    firstOrNull { it.id == defaultId && available(it) } ?: firstOrNull(available) ?: firstOrNull()

/** Resolves a persisted toolkit host against the hosts visible to one project. */
internal fun findToolkitHost(
    hosts: Map<ToolkitHostType, List<ToolkitHost>>,
    toolkit: Toolkit,
): ToolkitHost? {
    val host = toolkit.host
    if (host.type == LOCAL) return host
    val known = hosts[host.type].orEmpty()
    return known.firstOrNull { candidate -> candidate.id == host.id }
        ?: known.firstOrNull { candidate -> candidate.sshConfig?.id == host.backendId }
        ?: ToolkitHost.parseSshEndpoint(toolkit.name)?.let { endpoint ->
            known.firstOrNull { candidate -> candidate.id == ToolkitHost.Id(SSH, endpoint) }
        }
        ?: known.firstOrNull { candidate ->
            host.backendId == null && candidate.backendId == toolkit.name
        }
}
