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
 */
package io.xmake.project.profile

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.util.messages.Topic
import io.xmake.project.directory.LegacyProjectDirectory
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.profile.XMakeBuildProfileXml.PendingLegacyDirectory
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.project.toolkit.ToolkitManager
import io.xmake.utils.publish
import io.xmake.utils.runLatestInsteadOfCurrent
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jdom.Element

@Service(Service.Level.PROJECT)
@State(name = "XMakeBuildProfiles", storages = [Storage("xmake.xml")])
class XMakeBuildProfileManager(private val project: Project, private val scope: CoroutineScope) :
    PersistentStateComponent<Element> {

    private val stateLock = Any()
    private var currentProfiles = listOf<XMakeBuildProfile>()

    /** Retain legacy paths until their registration and any required WSL mapping are known. */
    private var pendingLegacyDirectories: Map<String, PendingLegacyDirectory> = emptyMap()

    private val wslMigration = lazy {
        scope.runLatestInsteadOfCurrent<List<WslDirectory>> { pending ->
            withContext(Dispatchers.IO) { migrateWslDirectories(pending) }
        }
    }

    override fun getState(): Element = synchronized(stateLock) {
        Element("XMakeBuildProfiles").also { element ->
            XMakeBuildProfileXml.writeProfiles(element, currentProfiles)
            XMakeBuildProfileXml.writeLegacyWorkingDirectories(element, pendingLegacyDirectories)
        }
    }

    override fun noStateLoaded() {
        val initialState = initialProfiles()
        synchronized(stateLock) {
            currentProfiles = initialState
            pendingLegacyDirectories = emptyMap()
        }
        updateWslMigration(emptyList())
    }

    private fun initialProfiles(): List<XMakeBuildProfile> =
        listOf(XMakeBuildProfile(toolkitId = ToolkitManager.getInstance().initialProfileToolkitId()))

    override fun loadState(state: Element) {
        // A malformed ID cannot be remapped safely because run configurations may still refer to it.
        // Isolate that record and let the next state write remove it from the persisted snapshot.
        val rawProfiles = XMakeBuildProfileXml.readProfiles(state)
        val loadedProfiles = XMakeBuildProfile.normalize(rawProfiles)
        val discardedIds = rawProfiles.map(XMakeBuildProfile::id).toSet() -
                loadedProfiles.map(XMakeBuildProfile::id).toSet()
        if (discardedIds.isNotEmpty()) {
            Log.warn("Discarding ${discardedIds.size} malformed or duplicate build profiles: IDs $discardedIds")
        }
        val loadedState = loadedProfiles.ifEmpty(::initialProfiles)
        val pendingDirectories = XMakeBuildProfileXml.readLegacyWorkingDirectories(state)
        val orphanedIds = pendingDirectories.keys - loadedState.mapTo(mutableSetOf(), XMakeBuildProfile::id)
        if (orphanedIds.isNotEmpty()) {
            Log.warn("Discarding legacy working directories of malformed profiles: IDs $orphanedIds")
        }
        synchronized(stateLock) {
            currentProfiles = loadedState
            pendingLegacyDirectories = pendingDirectories - orphanedIds
        }
        migratePendingLegacyDirectories()
    }

    /** Local, SSH and Windows-style WSL paths need only the persisted registration. */
    private fun migratePendingLegacyDirectories() {
        val pending = synchronized(stateLock) { pendingLegacyDirectories }
        if (pending.isEmpty()) return updateWslMigration(emptyList())
        val registered = ToolkitManager.getInstance().registrationsById()
        val (directories, remaining) = XMakeBuildProfileXml.resolveLegacyWorkingDirectories(
            pending, registered::get,
        )
        applyLegacyDirectories(pending - remaining.keys, directories)

        val wsl = remaining.mapNotNull { (id, entry) ->
            val host = registered[entry.toolkitId]?.host ?: return@mapNotNull null
            if (host.type == ToolkitHostType.WSL) WslDirectory(id, entry, host.id) else null
        }
        updateWslMigration(wsl)
    }

    private data class WslDirectory(val profileId: String, val entry: PendingLegacyDirectory, val hostId: ToolkitHost.Id)

    // An empty request cancels an old mapping, but ordinary profiles never start a worker.
    private fun updateWslMigration(paths: List<WslDirectory>) {
        if (paths.isNotEmpty() || wslMigration.isInitialized()) wslMigration.value(paths)
    }

    /** Even an enumerated distribution may need to run WSL to determine its mount root. */
    private suspend fun migrateWslDirectories(pending: List<WslDirectory>) {
        if (pending.isEmpty()) return
        val toolkits = ToolkitManager.getInstance()
        var waiting = pending
        while (waiting.isNotEmpty()) {
            val hosts = toolkits.wslHostsById.first { known -> waiting.any { it.hostId in known } }
            val (ready, missing) = waiting.partition { it.hostId in hosts }
            for (path in ready) {
                val distribution = hosts.getValue(path.hostId).requireWslDistribution()
                val localPath = distribution.getWindowsPath(path.entry.directory)
                coroutineContext.ensureActive()
                if (toolkits.registrationsById()[path.entry.toolkitId]?.host?.id != path.hostId) continue
                applyLegacyDirectories(mapOf(path.profileId to path.entry), listOf(LegacyProjectDirectory(null, localPath)))
            }
            waiting = missing
        }
    }

    private fun applyLegacyDirectories(entries: Map<String, PendingLegacyDirectory>, directories: List<LegacyProjectDirectory>) {
        if (directories.isEmpty()) return
        val target = project.xmakeProjectDirectories
        // Reloading the same profile ID creates a new pending entry. A completed mapping
        // belongs only to the exact request which started it, even if its text is unchanged.
        synchronized(stateLock) {
            if (entries.any { (id, entry) -> pendingLegacyDirectories[id] !== entry }) return
        }
        target.migrateLegacyProjectDirectories(directories)
        synchronized(stateLock) {
            pendingLegacyDirectories = pendingLegacyDirectories.filterNot { (id, entry) -> entries[id] === entry }
        }
    }

    val profiles: List<XMakeBuildProfile>
        get() = synchronized(stateLock) { currentProfiles }

    fun findProfile(id: String): XMakeBuildProfile? = synchronized(stateLock) {
        currentProfiles.firstOrNull { it.id == id }
    }

    fun replaceProfiles(profiles: List<XMakeBuildProfile>) {
        require(profiles.isNotEmpty()) { "At least one XMake build profile is required" }
        require(profiles.all { XMakeBuildProfile.isValidId(it.id) }) { "XMake build profile IDs are invalid" }
        require(profiles.map { it.id }.distinct().size == profiles.size) { "XMake build profile IDs must be unique" }
        require(profiles.all { it.name.isNotBlank() }) { "XMake build profile names must not be blank" }
        require(profiles.map { it.name.trim() }.distinct().size == profiles.size) {
            "XMake build profile names must be unique"
        }

        val replacement = profiles
            .map { it.copy(name = it.name.trim()) }
        val changed = synchronized(stateLock) {
            if (currentProfiles == replacement) {
                false
            } else {
                currentProfiles = replacement
                pendingLegacyDirectories = pendingLegacyDirectories.filter { (id, entry) ->
                    replacement.any { it.id == id && it.toolkitId == entry.toolkitId }
                }
                true
            }
        }
        if (!changed) return

        migratePendingLegacyDirectories()
        publishProfilesChanged()
    }

    internal fun importMigratedProfile(profile: XMakeBuildProfile): XMakeBuildProfile {
        require(XMakeBuildProfile.isValidId(profile.id)) { "Invalid XMake build profile ID: ${profile.id}" }
        val (importedProfile, changed) = synchronized(stateLock) {
            currentProfiles.firstOrNull { existing -> existing.id == profile.id }?.let { existing ->
                return@synchronized existing to false
            }
            val existingNames = currentProfiles.mapTo(mutableSetOf()) { existing -> existing.name.trim() }
            val imported = profile.copy(name = XMakeBuildProfile.uniqueName(profile.name, existingNames))
            currentProfiles = currentProfiles + imported
            imported to true
        }
        if (changed) publishProfilesChanged()
        return importedProfile
    }

    internal fun handleToolkitChanges() {
        val registered = ToolkitManager.getInstance().registrationsById()
        val shouldPublish = synchronized(stateLock) {
            val updatedProfiles = currentProfiles.map { profile ->
                val toolkitId = profile.toolkitId
                if (toolkitId != null && profile.id !in pendingLegacyDirectories && toolkitId !in registered) {
                    profile.copy(toolkitId = null)
                } else {
                    profile
                }
            }
            if (updatedProfiles == currentProfiles) {
                false
            } else {
                currentProfiles = updatedProfiles
                true
            }
        }
        if (shouldPublish) publishProfilesChanged()
        // A newly registered or detected toolkit may resolve retained legacy directories.
        migratePendingLegacyDirectories()
    }

    private fun publishProfilesChanged() =
        project.publish(TOPIC) { profilesChanged() }

    fun interface Listener {
        fun profilesChanged()
    }

    companion object {
        private val Log = logger<XMakeBuildProfileManager>()

        @Topic.ProjectLevel
        val TOPIC: Topic<Listener> = Topic.create("XMake build profiles changed", Listener::class.java)
    }
}

val Project.xmakeBuildProfiles: XMakeBuildProfileManager
    get() = getService(XMakeBuildProfileManager::class.java)
        ?: error("Failed to get XMakeBuildProfileManager for $this")
