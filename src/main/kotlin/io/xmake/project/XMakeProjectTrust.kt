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

package io.xmake.project

import com.intellij.ide.trustedProjects.TrustedProjectsListener
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project

/** Runs [action] when the project becomes trusted: an automatic xmake ask that arrived while
 *  the project was untrusted registers here, and the ask runs when the user trusts the
 *  project. The subscription lives as long as [owner]. Another project becoming trusted runs
 *  nothing (the platform's own onceWhenProjectTrusted lacks that match). */
fun Project.runWhenTrusted(owner: Disposable, action: () -> Unit) {
    ApplicationManager.getApplication().messageBus.connect(owner).subscribe(
        TrustedProjectsListener.TOPIC,
        object : TrustedProjectsListener {
            override fun onProjectTrusted(trusted: Project) {
                if (trusted === this@runWhenTrusted && !trusted.isDisposed) action()
            }
        },
    )
}
