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
 * @file        XMakeHost.kt
 *
 */

package io.xmake.clion.native

import com.intellij.openapi.project.Project
import com.jetbrains.cidr.cpp.toolchains.HostFactory
import com.jetbrains.cidr.cpp.toolchains.WSL
import com.jetbrains.cidr.system.HostData
import com.jetbrains.cidr.system.HostMachine
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.project.toolkit.displayNameOrType
import io.xmake.project.toolkit.sshConfigOrNull
import io.xmake.project.toolkit.wslDistributionOrNull
import java.io.File

/**
 * The platform host machine of a toolkit, built exactly the way CLion's own toolchains
 * build theirs (`CPPEnvironment.createHost` -> `HostFactory`). No CLion toolchain has to
 * be registered: `HostFactory.createWslHost` and `createOrGetRemoteHost` are public
 * static entry points, so the resolve model and the remote execution do not depend on a
 * derived "XMake - ..." toolchain.
 *
 * - LOCAL: `LocalHost` (plain ProcessBuilder)
 * - WSL:   `CLionWSLHost` (`WSLDistribution.patchCommandLine` + local wsl.exe)
 * - SSH:   `RemoteHost` (SSH channel + remote NIO file system + PathMapper)
 */
internal fun hostMachineOf(project: Project, contentRoot: File?, toolkit: Toolkit): HostMachine =
    when (toolkit.host.type) {
        ToolkitHostType.LOCAL -> HostFactory.createLocalHost()
        ToolkitHostType.WSL -> HostFactory.createWslHost(
            WSL(toolkit.host.wslDistributionOrNull()?.msId ?: toolkit.host.displayNameOrType()),
        )
        ToolkitHostType.SSH -> {
            val config = toolkit.host.sshConfigOrNull()
                ?: throw IllegalStateException("The XMake SSH host has no SSH configuration")
            HostFactory.createOrGetRemoteHost(
                HostData(config.id, config),
                toolkit.host.displayNameOrType(),
                project,
                contentRoot,
            )
        }
    }
