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
package io.xmake.project.directory

import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VfsUtilCore
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.project.profile.xmakeBuildProfiles
import io.xmake.utils.path.WorkingDirectoryResolver
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Service(Service.Level.PROJECT)
class XMakeBuildDirectoryExclusions(
    private val project: Project,
) : Disposable {

    init {
        val connection = project.messageBus.connect(this)
        connection.subscribe(
            XMakeBuildProfileManager.TOPIC,
            XMakeBuildProfileManager.Listener { refreshLater() },
        )
        // A project can acquire its Xmake directory after startup, including through legacy profile migration.
        connection.subscribe(
            XMakeProjectDirectoryManager.TOPIC,
            XMakeProjectDirectoryManager.Listener { refreshLater() },
        )
    }

    private fun refreshLater() {
        ApplicationManager.getApplication().invokeLater(
            { if (!project.isDisposed) applyExclusions(excludedDirectoryUrls(project)) },
            ModalityState.nonModal(),
        )
    }

    override fun dispose() {
    }

    internal fun applyExclusions(urls: List<String>) {
        if (urls.isEmpty()) return
        for (module in ModuleManager.getInstance(project).modules) {
            ModuleRootModificationUtil.updateModel(module) { model ->
                for (entry in model.contentEntries) {
                    for (url in urls) {
                        if (VfsUtilCore.isEqualOrAncestor(entry.url, url) && url !in entry.excludeFolderUrls) {
                            entry.addExcludeFolder(url)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private val Log = logger<XMakeBuildDirectoryExclusions>()

        /** The generated directories the platform must exclude from content roots: the
         *  profile build directories and xmake's project cache. A project view hides
         *  excluded directories by default, so they neither appear nor get indexed. */
        fun excludedDirectoryUrls(project: Project): List<String> {
            val root = projectDirectory(project) ?: return emptyList()
            return (buildDirectoryUrls(project, root) + VfsUtil.pathToUrl("$root/.xmake")).distinct()
        }

        fun buildDirectoryUrls(project: Project): List<String> {
            val root = projectDirectory(project) ?: return emptyList()
            return buildDirectoryUrls(project, root)
        }

        private fun projectDirectory(project: Project): String? {
            // The sync destination defaults to the IDE root even for an unrelated project.
            // Check for Xmake before asking for any build profiles.
            val state = project.xmakeProjectDirectories.state
            if (state.localDirectory.isBlank() && state.hostDirectories.isEmpty() && !project.hasRootXMakeLua) return null
            return try {
                XMakeProjectDirectoryResolver(project, state).resolveLocalSyncDirectory()
            } catch (error: RuntimeConfigurationError) {
                Log.info("No XMake build directories are excluded: ${error.localizedMessage}")
                null
            }
        }

        private fun buildDirectoryUrls(project: Project, projectDirectory: String): List<String> {
            return project.xmakeBuildProfiles.profiles
                .asSequence()
                .map { profile -> profile.buildDirectory.trim().ifEmpty { DEFAULT_BUILD_DIRECTORY } }
                .mapNotNull { directory ->
                    if (File(directory).isAbsolute)
                        resolveDirectorySetting(project, directory)
                    else
                        "$projectDirectory/$directory"
                }
                .distinct()
                .map(VfsUtil::pathToUrl)
                .toList()
        }

        private fun resolveDirectorySetting(project: Project, directory: String): String? = try {
            WorkingDirectoryResolver.resolve(project, directory).takeIf(String::isNotEmpty)
        } catch (error: RuntimeException) {
            Log.warn("The XMake build directory setting '$directory' did not resolve: ${error.message}")
            null
        }

        private const val DEFAULT_BUILD_DIRECTORY = "build"
    }
}

class XMakeBuildDirectoryExcludeActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        val exclusions = project.service<XMakeBuildDirectoryExclusions>()
        val urls = withContext(Dispatchers.IO) { XMakeBuildDirectoryExclusions.excludedDirectoryUrls(project) }
        if (urls.isEmpty()) return
        withContext(Dispatchers.EDT) {
            if (!project.isDisposed) exclusions.applyExclusions(urls)
        }
    }
}
