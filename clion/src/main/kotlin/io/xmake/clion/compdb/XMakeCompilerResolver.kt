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

package io.xmake.clion.compdb

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.jetbrains.cidr.lang.toolchains.CidrToolEnvironment
import com.jetbrains.cidr.lang.workspace.compiler.OCCompilerKind
import com.jetbrains.cidr.lang.workspace.compiler.resolver.OCCompilerResolver
import java.nio.file.Path

/** Claims the compilers this plugin owns ahead of the platform's version-based
 *  resolver: the two ARM Compiler frontends (armcc is an EDG frontend and
 *  armclang is a clang, so they are not one family) and SDCC. armclang reports
 *  a banner containing "clang", so the version resolver would otherwise route
 *  it through the generic Clang kind and its ARM target and GNU-dialect
 *  handling would never run. No other name is claimed: every compiler this
 *  plugin does not own — gcc, clang, MSVC, Intel, IAR, Keil C51 — reaches the
 *  platform chain, and a compiler no resolver claims simply gets no kind. */
class XMakeCompilerResolver : OCCompilerResolver {

    override fun resolveOrNull(
        project: Project,
        compilerExecutable: Path,
        environment: CidrToolEnvironment,
    ): OCCompilerKind? {
        val name = compilerExecutable.fileName?.toString()?.lowercase()?.removeSuffix(".exe") ?: return null
        return when {
            // ARM Compiler 5 (armcc).
            name.startsWith("armcc") -> {
                markClaimedCompiler(project)
                XMakeArmccCompilerKind
            }
            // Arm Compiler 6: the armclang compiler and the armcl driver.
            name.startsWith("armcl") -> {
                markClaimedCompiler(project)
                XMakeArmclangCompilerKind
            }
            // SDCC.
            name.startsWith("sdcc") -> {
                markClaimedCompiler(project)
                XMakeSdccCompilerKind
            }
            else -> null
        }
    }
}

/** Whether a compile-commands document names a compiler this plugin claims.
 *  Kept as a fallback for storages written before the claim marker existed;
 *  it cannot recognize armclang (the document contains "clang"). Only the
 *  three families this plugin owns count: an arbitrary Windows executable is
 *  not a claim. */
internal fun claimedCompilerIn(compileCommands: String): Boolean {
    val known = listOf("gcc", "g++", "clang", "clang++", "cl.exe", "clang-cl", "icx", "icpx", "dpcpp")
    val lower = compileCommands.lowercase()
    return known.none { it in lower } &&
            ("armcc" in lower || "armcl" in lower || "sdcc" in lower)
}

/** Marks the project as one where this plugin supplied a compiler kind. The
 *  compilation-database storage serializes the kind by class name and the
 *  external-system class loader cannot restore a third-party kind on the next
 *  start, so the storage has to be dropped after the last save. Persisted, so
 *  a session that opens the project without re-resolving still drops it. */
internal const val CLAIMED_COMPILER_KEY = "io.xmake.compdb.claimedCompiler"

// The disposer runs when the project's services may already be gone, so the
// values it reads live in project user data. The claim is also persisted, so a
// session that opens the project without re-resolving still drops the storage;
// the persisted copy is hydrated into user data at startup.
private val CLAIMED_COMPILER_USER_KEY = Key.create<Boolean>("io.xmake.compdb.claimedCompiler.session")
private val ARTIFACT_PATH_USER_KEY = Key.create<String>("io.xmake.compdb.artifactPath.session")

internal fun markClaimedCompiler(project: Project) {
    project.putUserData(CLAIMED_COMPILER_USER_KEY, true)
    PropertiesComponent.getInstance(project).setValue(CLAIMED_COMPILER_KEY, true)
}

/** Drops the marker once the storage it protected is gone, so a project that
 *  later builds with an ordinary compiler stops dropping its storage. The
 *  project may already be disposing; a failed write only leaves the old
 *  marker behind, which is what the previous behavior did anyway. */
internal fun clearClaimedCompiler(project: Project) {
    project.putUserData(CLAIMED_COMPILER_USER_KEY, false)
    runCatching {
        PropertiesComponent.getInstance(project).setValue(CLAIMED_COMPILER_KEY, false)
    }
}

internal fun wasCompilerClaimed(project: Project): Boolean =
    project.getUserData(CLAIMED_COMPILER_USER_KEY) == true

/** Carries a claim recorded in an earlier session into this session's user
 *  data: a project that opens without re-resolving still drops its storage. */
internal fun hydratePersistedClaim(project: Project) {
    if (PropertiesComponent.getInstance(project).getBoolean(CLAIMED_COMPILER_KEY, false)) {
        project.putUserData(CLAIMED_COMPILER_USER_KEY, true)
    }
}

internal fun recordArtifactPath(project: Project, path: String?) {
    if (path.isNullOrBlank()) return
    project.putUserData(ARTIFACT_PATH_USER_KEY, path)
}

internal fun recordedArtifactPath(project: Project): String? =
    project.getUserData(ARTIFACT_PATH_USER_KEY)
