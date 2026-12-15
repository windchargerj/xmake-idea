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
 * @file        XMakeModel.kt
 *
 */

package io.xmake.run.command

import java.nio.file.Files
import java.nio.file.Path
import com.intellij.openapi.diagnostic.logger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.nio.file.NoSuchFileException

/** The parsed contents of project-model.json (schema v1); only the fields the workspace
 *  consumes are kept. */
data class XMakeModel(
    val project: XMakeModelProject,
    val configuration: XMakeModelConfiguration,
    val targets: List<XMakeModelTarget>,
)

data class XMakeModelProject(val dir: String)

data class XMakeModelConfiguration(
    val id: String,
    val name: String,
    val plat: String,
    val arch: String,
    val mode: String,
    val builddir: String,
    val toolchains: List<XMakeModelToolchain>,
)

data class XMakeModelToolchain(
    val name: String,
    val tools: Map<String, String>,
    val runenvs: Map<String, String>,
)

/** The environments `xmake run` would apply to a target: `add_runenvs` (values joined
 *  with the host's path separator, appended to the base) and `set_runenv` (replacements). */
data class XMakeModelRunenvs(
    val add: Map<String, String> = emptyMap(),
    val set: Map<String, String> = emptyMap(),
) {
    val isEmpty: Boolean get() = add.isEmpty() && set.isEmpty()
}

data class XMakeModelTarget(
    val name: String,
    val kind: String,
    /** xmake's explicit `set_default` value; null when the target did not set it. */
    val default: Boolean? = null,
    /** The built executable, as xmake spells it on the build host; null for targets
     *  that do not produce one (phony, header-only). */
    val targetfile: String? = null,
    /** The directory the target runs in; null when xmake reports none. */
    val rundir: String? = null,
    /** The environments `xmake run` applies; null when the target declares none. */
    val runenvs: XMakeModelRunenvs? = null,
    /** The arguments `xmake run` would pass; empty when the target declares none. */
    val runargs: List<String> = emptyList(),
    /** The precompiled header per language kind (\c\/"cxx"), as the build host
     *  spells it; null when the target declares none. */
    val pch: Map<String, String>? = null,
    val deps: List<String>,
    val toolchains: List<String>,
    val includedirs: List<XMakeModelEntry>,
    val defines: List<XMakeModelEntry>,
    val sourcebatches: List<XMakeModelBatch>,
)

/** One declared value with its origin ("self", "package::zlib", ...). */
data class XMakeModelEntry(val value: String, val source: String)

data class XMakeModelBatch(
    val rulename: String,
    val sourcekind: String,
    val language: String,
    val files: List<XMakeModelFile>,
)

data class XMakeModelFile(
    val path: String,
    val objectfile: String?,
    val arguments: List<String>,
)

/** Parses the model file written by the bundled model.lua exporter. Returns null when the
 *  file is not there or cannot be read, is not valid JSON, carries no targets, or names a
 *  schema this build cannot read (a future exporter met an old plugin); each reason leaves
 *  its own line in the log. */
fun parseXMakeModel(path: Path): XMakeModel? {
    val contents = try {
        Files.readString(path)
    } catch (absent: NoSuchFileException) {
        modelLog.info("No XMake project model was generated yet: nothing at $path")
        return null
    } catch (read: IOException) {
        modelLog.warn("Could not read the XMake project model at $path", read)
        return null
    }
    val root = try {
        Json.parseToJsonElement(contents).jsonObject
    } catch (error: IllegalArgumentException) {
        modelLog.warn("The XMake project model at $path is not valid JSON", error)
        return null
    }
    val version = (root["version"] as? JsonPrimitive)?.takeIf { it.isString || it.content.isNotEmpty() }?.content
    if (version != null && version != "1") {
        modelLog.warn("The XMake project model at $path names schema $version, this build reads 1")
        return null
    }
    val project = root.obj("project") ?: run {
        modelLog.warn("The XMake project model at $path carries no project section")
        return null
    }
    val configuration = root.obj("configuration") ?: run {
        modelLog.warn("The XMake project model at $path carries no configuration section")
        return null
    }
    val model = try {
        XMakeModel(
            project = XMakeModelProject(dir = project.string("dir") ?: ""),
            configuration = XMakeModelConfiguration(
                id = configuration.string("id") ?: "",
                name = configuration.string("name") ?: "",
                plat = configuration.string("plat") ?: "",
                arch = configuration.string("arch") ?: "",
                mode = configuration.string("mode") ?: "",
                builddir = configuration.string("builddir") ?: "",
                toolchains = configuration.array("toolchains").map(::parseToolchain),
            ),
            targets = root.array("targets").map(::parseTarget),
        )
    } catch (error: IllegalArgumentException) {
        modelLog.warn("The XMake project model at $path carries an entry of an unreadable shape", error)
        return null
    }
    if (model.targets.isEmpty()) {
        modelLog.info("The XMake project model at $path names no targets")
        return null
    }
    return model
}

private val modelLog = logger<XMakeModel>()

private fun parseToolchain(element: kotlinx.serialization.json.JsonElement): XMakeModelToolchain {
    val obj = element.jsonObject
    return XMakeModelToolchain(
        name = obj.string("name") ?: "",
        tools = obj.obj("tools")?.entries?.associate { it.key to it.value.jsonPrimitive.content } ?: emptyMap(),
        runenvs = obj.obj("runenvs")?.entries?.associate { it.key to it.value.jsonPrimitive.content } ?: emptyMap(),
    )
}

private fun parseEntry(element: kotlinx.serialization.json.JsonElement): XMakeModelEntry {
    val obj = element.jsonObject
    return XMakeModelEntry(
        value = obj.string("value") ?: "",
        source = obj.string("source") ?: "self",
    )
}

private fun parseTarget(element: kotlinx.serialization.json.JsonElement): XMakeModelTarget {
    val obj = element.jsonObject
    return XMakeModelTarget(
        name = obj.string("name") ?: "",
        kind = obj.string("kind") ?: "",
        default = obj.boolean("default"),
        targetfile = obj.string("targetfile"),
        rundir = obj.string("rundir"),
        runenvs = obj.obj("runenvs")?.let { runenvs ->
            XMakeModelRunenvs(
                add = runenvs.obj("add")?.entries?.associate { it.key to it.value.jsonPrimitive.content }
                    ?: emptyMap(),
                set = runenvs.obj("set")?.entries?.associate { it.key to it.value.jsonPrimitive.content }
                    ?: emptyMap(),
            )
        }?.takeUnless { it.isEmpty },
        runargs = obj.array("runargs").map { it.jsonPrimitive.content },
        pch = obj.obj("pch")?.entries?.associate { it.key to it.value.jsonPrimitive.content },
        deps = obj.array("deps").map { it.jsonPrimitive.content },
        toolchains = obj.array("toolchains").map { it.jsonPrimitive.content },
        includedirs = obj.array("includedirs").map(::parseEntry),
        defines = obj.array("defines").map(::parseEntry),
        sourcebatches = obj.array("sourcebatches").map { batch ->
            val b = batch.jsonObject
            XMakeModelBatch(
                rulename = b.string("rulename") ?: "",
                sourcekind = b.string("sourcekind") ?: "",
                language = b.string("language") ?: "",
                files = b.array("files").map { fileElement ->
                    val f = fileElement.jsonObject
                    XMakeModelFile(
                        path = f.string("path") ?: "",
                        objectfile = f.string("objectfile"),
                        arguments = f.array("arguments").map { it.jsonPrimitive.content },
                    )
                },
            )
        },
    )
}

private fun JsonObject.string(name: String): String? =
    (this[name] as? JsonPrimitive)?.takeIf { it.isString || it.content.isNotEmpty() }?.content

private fun JsonObject.boolean(name: String): Boolean? =
    (this[name] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject

private fun JsonObject.array(name: String): JsonArray = (this[name] as? JsonArray) ?: JsonArray(emptyList())
