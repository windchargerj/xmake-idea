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
 * @file        XMakeModelCommitter.kt
 *
 */

package io.xmake.clion.native

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.jetbrains.cidr.lang.toolchains.CidrCompilerSwitches
import com.jetbrains.cidr.lang.toolchains.CidrToolEnvironment
import com.jetbrains.cidr.lang.workspace.OCResolveConfiguration
import com.jetbrains.cidr.lang.workspace.OCVariant
import com.jetbrains.cidr.lang.workspace.OCWorkspace
import io.xmake.clion.compdb.XMakeArmccCompilerKind
import io.xmake.run.command.RemotePathMapper
import io.xmake.run.command.XMakeModel
import io.xmake.run.command.XMakeModelTarget
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private val Log = logger<XMakeWorkspace>()

/** Commits the generated XMake model into the platform's workspace model and owns
 *  the state of that commit. */
internal class XMakeModelCommitter(
    private val project: Project,
    private val owner: XMakeWorkspace,
) {
    /** The configuration ids this model committed, refreshed on every commit and
     *  restored from the persisted state, so a target renamed between two sessions
     *  does not leave a stale configuration behind. */
    @Volatile
    internal var knownConfigIds: Set<String> = emptySet()

    /** The environment of the last commit per target: the debugger reuses the one of
     *  the target being debugged, so its probes and tools resolve exactly what that
     *  target's toolchain provides. */
    internal val lastEnvironments =
        ConcurrentHashMap<String, com.jetbrains.cidr.cpp.toolchains.CPPEnvironment>()

    /** The environment of the last commit, whichever target filled it; the fallback
     *  when the debugged target has none. */
    @Volatile
    internal var lastEnvironment: com.jetbrains.cidr.cpp.toolchains.CPPEnvironment? = null

    /** The source files of the last committed model, normalized with '/'. A content
     *  change to a source the model does not know yet is a file that xmake's glob has
     *  not collected — the VFS coalesces a create followed by its first write into a
     *  single content event, so the event type alone cannot tell them apart. */
    @Volatile
    internal var knownSourcePaths: Set<String> = emptySet()

    /** The targets of the last committed model (name -> kind), refreshed on every
     *  commit, so run-configuration checks can reject an unknown target without
     *  touching the disk on the EDT. Empty when the workspace is unlinked. */
    @Volatile
    internal var committedTargets: Map<String, String> = emptyMap()

    /** Maps the model's source batches into per-configuration resolve data and commits
     *  the whole model as one client update. The shape mirrors CLion's own
     *  ExternalOCWorkspaceUpdater: configurations plus compiler settings are registered,
     *  then a CompilerInfoCache session schedules the compiler probes that fill in the
     *  system headers, predefined macros and language features. */
    internal fun commitModel(model: XMakeModel) {
        val workspace = OCWorkspace.getInstance(project)
        val modifiable = workspace.getModifiableModel(XMakeWorkspace.CLIENT_KEY)
        val cache = com.jetbrains.cidr.lang.workspace.compiler.CompilerInfoCache()
        val session = cache.createSession<String>(
            com.intellij.openapi.progress.EmptyProgressIndicator(),
            modifiable.interner,
        )
        // Every target gets the environment of its own primary toolchain, so a mixed
        // project (MSVC + MinGW, local + WSL) probes and debugs with the right toolset
        // and run environment instead of the first one in the configuration.
        val toolchainsByName = model.configuration.toolchains.associateBy { it.name }
        val environments = HashMap<String, com.jetbrains.cidr.cpp.toolchains.CPPEnvironment>()
        fun environmentFor(target: XMakeModelTarget): com.jetbrains.cidr.cpp.toolchains.CPPEnvironment {
            val primary = target.toolchains.firstNotNullOfOrNull { name ->
                toolchainsByName[name]?.takeIf { it.tools.isNotEmpty() }
            } ?: model.configuration.toolchains.firstOrNull()
            val key = primary?.name ?: ""
            return environments.getOrPut(key) {
                modelEnvironment(project, owner.contentRoot, model, primary)
                    ?: throw IllegalStateException("No XMake toolkit is configured for this project")
            }
        }
        try {
            modifiable.setClientVersion(1)
            val mapper = modelPathMapper(project)
                ?: throw IllegalStateException("No XMake toolkit is configured for this project")
            val localBase = modelBaseDirectory(model, mapper)
                ?: throw IllegalStateException(
                    "The XMake project directory (" + model.project.dir + ") has no locally " +
                        "readable form; for SSH projects the sources must be synced to the " +
                        "local project directory.",
                )
            // The compile commands run in the host's own directory: a relative include
            // flag (-Iinc) must resolve where the compiler runs, not in the local sync
            // copy, or CLion looks for the header on the wrong machine.
            val workingDir = buildWorkingDirectory(project, model, localBase)
            val configuration = model.configuration
            val knownSources = mutableSetOf<String>()
            // A target can be renamed or deleted between reloads: the ids this model
            // committed last time (and any persisted from an earlier session) are
            // removed unless the new model still names them. The prefix keeps a
            // compilation database's configurations out of the set.
            val newIds = model.targets
                .map { XMakeWorkspace.CONFIG_ID_PREFIX + configuration.id + ":" + it.name }
                .toSet()
            (knownConfigIds - newIds).forEach { stale ->
                modifiable.getConfigurationById(stale)?.let { existing ->
                    runCatching { modifiable.removeConfiguration(existing) }
                }
            }
            session.setExpectedJobsCount(model.targets.size)
            val stats = CommitStats()
            for (target in model.targets) {
                val configId = XMakeWorkspace.CONFIG_ID_PREFIX + configuration.id + ":" + target.name
                // Same id as the previous commit: replace it instead of failing with
                // "already exists".
                modifiable.getConfigurationById(configId)?.let { existing ->
                    runCatching { modifiable.removeConfiguration(existing) }
                }
                val environment = environmentFor(target)
                val config = modifiable.addConfiguration(
                    configId,
                    target.name,
                    OCVariant(configuration.plat, configuration.arch, configuration.mode),
                    environment.supportedFileSeparators,
                )
                commitTarget(model, config, target, localBase, workingDir, environment, mapper, knownSources, stats)
                session.schedule(configId, config, environment, XMakeWorkspace.CLIENT_KEY)
                lastEnvironments[target.name] = environment
                lastEnvironment = environment
            }
            // The probes are asynchronous: wait for every scheduled job, otherwise the
            // settings are committed without their headers/defines/features (an empty
            // headerSearchPaths is exactly what "no system headers" looks like).
            val probeMessages = com.intellij.util.containers.MultiMap.create<
                String, com.jetbrains.cidr.lang.workspace.compiler.CompilerInfoCache.Message>()
            session.waitForAll(probeMessages)
            // The probe messages carry the reason a compiler could not be measured; a
            // silent empty header list is exactly a failed probe.
            for ((configId, messageList) in probeMessages.entrySet()) {
                for (message in messageList) {
                    Log.warn(
                        "Compiler probe [" + configId + "] " + message.getType() + ": " + message.getText(),
                    )
                }
            }
            if (probeMessages.isEmpty) {
                Log.info("Compiler probe returned no messages")
            }
            modifiable.preCommit()
            runBlocking { modifiable.commitAndContribute() }
            knownConfigIds = newIds
            knownSourcePaths = knownSources
            // A target the model no longer names must not keep serving its old
            // environment to the debugger.
            lastEnvironments.keys.retainAll(model.targets.map { it.name }.toSet())
            committedTargets = model.targets.associate { it.name to it.kind }
            val committed = OCWorkspace.getInstance(project).configurations
            Log.info(
                "Committed the XMake model: " + model.targets.size + " targets; OCWorkspace now has " +
                    committed.size + " configurations, sources=" + committed.sumOf { it.sources.size } +
                    ", module=" + (owner.module?.name ?: "<none>"),
            )
            if (stats.skippedLanguages.isNotEmpty() || stats.missingFiles > 0) {
                Log.info(
                    "Sources the IDE could not resolve: languages=" + stats.skippedLanguages +
                        " (no CLion language kind), unreadable files=" + stats.missingFiles,
                )
            }
        } finally {
            runCatching { session.dispose() }
            modifiable.dispose()
        }
    }

    /** What one commit resolved vs skipped; the summary makes an incomplete model
     *  visible instead of just shrinking the source count. */
    private class CommitStats {
        val skippedLanguages = mutableSetOf<String>()
        var missingFiles = 0
        var committed = 0
    }

    /** Fills one resolve configuration from one model target: the compiler and the
     *  command's switches per language, and every source file of the batch. System
     *  headers, predefined macros and language features are left to the compiler probes
     *  scheduled by [commitModel] — the platform owns that knowledge. */
    private fun commitTarget(
        model: XMakeModel,
        config: OCResolveConfiguration.ModifiableModel,
        target: XMakeModelTarget,
        localBase: File,
        workingDir: File,
        environment: CidrToolEnvironment,
        mapper: RemotePathMapper,
        knownSources: MutableSet<String>,
        stats: CommitStats,
    ) {
        for (batch in target.sourcebatches) {
            val languageKind = languageKindOf(batch.language)
            if (languageKind == null) {
                // Unknown to the IDE (CUDA, ObjC, raw asm): the target loses those
                // sources, so say so instead of letting the source count shrink silently.
                stats.skippedLanguages += batch.language
                continue
            }
            val files = batch.files.filter { it.arguments.size > 1 }
            if (files.isEmpty()) continue

            val representative = files.first()
            val executable = target.toolchainExecutable(model, batch.language)
            val kind = compilerKindOf(project, executable, environment)
            // AC5's in-function `__asm { ... }` blocks are Microsoft-style asm; clangd
            // parses them only when told the dialect. The flag is parser-only: the probe
            // filter and the compile-file options filter both drop it, so armcc never
            // sees it.
            val parserSwitches = when (kind) {
                XMakeArmccCompilerKind -> listOf("-fasm-blocks")
                else -> emptyList()
            }
            // The precompiled header rides as a plain -include switch: the compiler
            // probe extracts it into the PCH mapping, no special workspace API needed.
            val pchSwitches = target.pch?.get(batch.language)?.takeIf(String::isNotBlank)
                ?.let { header -> listOf("-include", localFile(localBase, header, mapper)?.path ?: header) }
                ?: emptyList()
            val languageSettings = config.getLanguageCompilerSettings(languageKind)
            executable?.let {
                // The compiler is spelled for the toolkit host, exactly as the build runs
                // it: a WSL path becomes File("\usr\bin\gcc") — the form CLion's own WSL
                // toolchain uses and its process patch turns back into /usr/bin/gcc. A
                // \wsl.localhost UNC is a Windows file view and cannot execute an ELF, so
                // the probes would fail and leave every system include unresolved.
                languageSettings.setCompiler(kind, File(it), workingDir)
            }
            languageSettings.setCompilerSwitches(
                CidrCompilerSwitches(
                    probeSafeSwitches(representative.arguments.drop(1), representative.path) +
                        parserSwitches + pchSwitches,
                ),
            )

            val localFileSystem = LocalFileSystem.getInstance()
            for (file in files) {
                val resolved = localFile(localBase, file.path, mapper)
                if (resolved == null) {
                    stats.missingFiles++
                    continue
                }
                val source = localFileSystem.findFileByNioFile(resolved.toPath())
                if (source == null) {
                    stats.missingFiles++
                    continue
                }
                knownSources += resolved.path.replace(File.separatorChar, '/')
                stats.committed++
                val fileSettings = config.addSource(source, languageKind)
                fileSettings.setCompilerSwitches(
                    CidrCompilerSwitches(
                        probeSafeSwitches(file.arguments.drop(1), file.path) + parserSwitches + pchSwitches,
                    ),
                )
            }
        }
    }
}
