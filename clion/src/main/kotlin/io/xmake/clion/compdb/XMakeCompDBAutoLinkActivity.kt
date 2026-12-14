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
 * @file        XMakeCompDBAutoLinkActivity.kt
 *
 */
package io.xmake.clion.compdb

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.util.Disposer
import io.xmake.clion.native.XMakeWorkspace
import io.xmake.clion.native.hasLinkedWorkspace
import io.xmake.run.command.compileCommandsFile

class XMakeCompDBAutoLinkActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        if (project.isDisposed) return
        // The disposer below cannot read the project's settings, so the artifact
        // this project resolves is recorded while the services are still alive,
        // and a claim from an earlier session is carried into this one.
        hydratePersistedClaim(project)
        recordArtifactPath(project, compileCommandsFile(project)?.toString())
        // Registered for the project's disposal, which runs after the compilation
        // database storage has flushed its last save, so the drop cannot be undone.
        Disposer.register(project, Disposable { dropCompilationDatabaseStorageIfClaimed(project) })
        // The native workspace owns the resolve model once linked; the compilation
        // database stays available only as the fallback of an unlinked project. A
        // project that ever linked keeps it that way: the auto-link stays off until
        // the user re-links the database themselves.
        if (project.service<XMakeWorkspace>().hasEverLinkedNativeModel()) return
        if (project.hasLinkedWorkspace) return
        project.service<XMakeCompDBToolchainBindingService>().bindBeforeLink()
        autoLinkCompilationDatabase(project)
    }
}
