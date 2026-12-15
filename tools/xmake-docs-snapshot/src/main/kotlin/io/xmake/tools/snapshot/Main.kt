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
 * @file        Main.kt
 */
package io.xmake.tools.snapshot

import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val DEFAULT_SNAPSHOT_PATH = "src/main/resources/scripts/xmake-api-docs-signatures.json"

private val PAGE_SCOPE = mapOf(
    "project-target.md" to "target",
    "custom-rule.md" to "rule",
    "configuration-option.md" to "option",
    "custom-toolchain.md" to "toolchain",
    "plugin-and-task.md" to "task",
    "package-dependencies.md" to "package",
    "global-interfaces.md" to "root",
    "conditions.md" to "root",
    "helper-interfaces.md" to "root",
)

private val FLAT_SCOPES = setOf("target", "root")
private val SCOPED = listOf("package", "toolchain", "rule", "option", "task")

private val SECTION = Regex("^## ([a-z_][a-z0-9_]*)[ \\t]*$", RegexOption.MULTILINE)
private val SCOPE_API = Regex("^(set|add|del|remove|on|before|after)_")
private val SCRIPT_API = Regex("^(on|before|after)_")
private val SEPARATOR = Regex(":?-+:?")
private val PROTOTYPE_SPLIT = Regex("\n#### |\n### |\n## ")
private val LUA_BLOCK = Regex("```lua\\s*\\n(.*?)\\n```", RegexOption.DOT_MATCHES_ALL)
private val CALL_START = Regex("([a-z_][a-z0-9_]*)\\s*\\(")
private val NAME = Regex("[A-Za-z_][\\w|]*")
private val TYPE = Regex("<\\s*(.*?)\\s*>", RegexOption.DOT_MATCHES_ALL)
private val CALLBACK_TYPE = Regex("function\\s*(?:\\(([^)]*)\\))?")
private val RETURNS = Regex("\\s*:\\s*<\\s*(.*?)\\s*>\\s*", RegexOption.DOT_MATCHES_ALL)
private val UNESCAPED_PIPE = Regex("(?<!\\\\)\\|")
private val SUMMARY = Regex("^### (.+)$", RegexOption.MULTILINE)

private const val PROTOTYPE_HEADING = "#### Function Prototype"
private const val PARAMETER_HEADING = "#### Parameter Description"
private const val FLAGS_TABLE = "{\$flags}"
private const val VISIBILITY_KEY = "public|interface|private"
private val PARAMETER_TABLE_HEADER = listOf("Parameter", "Description")
private val NESTING = mapOf('(' to 1, '{' to 1, '<' to 1, ')' to -1, '}' to -1, '>' to -1)

private val PRETTY_JSON = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
}

private data class CliOptions(
    val docs: Path,
    val out: Path,
    val previous: Path,
    val runtime: Path?,
    /** The commit of the documentation checkout; a strict run refuses to go without it. */
    val docsCommit: String?,
    /** Whether a fact the pages no longer state stops the run unless it is registered. */
    val strict: Boolean,
    /** The registered kept facts; the file bundled with the tool where none is named. */
    val keptFacts: Path?,
)

private data class ParsedArgument(
    val name: String,
    val type: String,
    val callback: List<String>?,
)

private data class ParsedOption(
    val names: List<String>,
    val kind: String,
    val row: String,
)

private data class ParsedParameter(
    val name: String,
    val type: String,
    val description: String?,
)

private data class ParsedPrototype(
    val params: List<String>,
    val valueParameter: String?,
    val parameters: List<ParsedParameter>,
    val options: List<ParsedParameter>,
    val summary: String?,
    val returns: String?,
)

private class DocumentedApi(
    val pages: MutableMap<String, ParsedPrototype?> = LinkedHashMap(),
    val enums: MutableMap<String, List<String>> = LinkedHashMap(),
)

private data class SnapshotBuild(
    val snapshot: JsonObject,
    val keptValues: List<KeptValues>,
    /** The entries no page describes, carried over from the previous snapshot. */
    val manual: List<String>,
)

/** Values of one parameter that the pages no longer list and the snapshot keeps. */
private data class KeptValues(val entry: String, val parameter: String, val values: List<String>)

/** The kept facts a strict run may keep, each with the reason it is allowed to. */
private data class KeptFacts(
    /** Entry name -> why it stays. */
    val entries: Map<String, String> = emptyMap(),
    /** Entry -> parameter -> the values allowed to stay, and why. */
    val values: Map<String, Map<String, AllowedValues>> = emptyMap(),
    /** A documented API the baseline runtime names no more -> why its entry stays. */
    val unknownToRuntime: Map<String, String> = emptyMap(),
)

/** The values of one parameter a strict run may keep. */
private data class AllowedValues(val reason: String, val values: List<String>)

/** Where an entry's facts come from: a page (`docs`), a page with values kept from the previous
 *  snapshot (`kept`), or the previous snapshot alone (`manual`). */
private const val DOCS = "docs"
private const val KEPT = "kept"
private const val MANUAL = "manual"
private const val KEPT_FACTS_RESOURCE = "/kept-facts.json"
private val COMMIT = Regex("^[0-9a-fA-F]{7,40}$")

private data class PreviousSnapshot(
    val xmakeVersion: String?,
    val signatures: JsonObject,
)

fun main(args: Array<String>) {
    exitProcess(run(args))
}

internal fun run(args: Array<String>, out: PrintStream = System.out): Int {
    val options = parseArgs(args, out) ?: return 1

    val previousSnapshot = readPreviousSnapshot(options.previous)
    val previous = previousSnapshot.signatures
    if (previous.isEmpty()) {
        out.println("WARNING: no previous snapshot to merge with; manual facts would be lost")
    }

    val unread = mutableListOf<String>()
    val (apis, notes) = parseCheckout(options.docs, unread)
    if (unread.isNotEmpty()) {
        out.println("prototype text outside the documented grammar:")
        for (item in unread) {
            out.println("    $item")
        }
        return 1
    }

    val runtimePayload = options.runtime?.let { loadRuntimePayload(readNormalizedText(it)) }
    val runtimeVersion = (runtimePayload?.get("xmake_version") as? JsonPrimitive)
        ?.content
        ?.takeIf { it.isNotBlank() }
    val baselineVersion = runtimeVersion ?: previousSnapshot.xmakeVersion

    val build = buildSnapshot(apis, previous)
    val snapshot = build.snapshot

    val typedCount = apis.count { (_, entry) -> entry.pages.values.any { it != null } }
    out.println("documented APIs: ${apis.size} | with typed parameters: $typedCount")
    out.println("sections without a typed prototype (${notes.size}):")
    for (note in notes) {
        out.println("    $note")
    }
    val describedRecords = snapshot.values.map { it.jsonObject }.filter { "parameters" in it }
    out.println(
        "snapshot entries describing the call: ${describedRecords.size}" +
            " | with a summary: ${describedRecords.count { "summary" in it }}" +
            " | with option keys: ${describedRecords.count { "options" in it }}" +
            " | with a return type: ${describedRecords.count { "returns" in it }}",
    )
    out.println("entries no page describes, kept from the previous snapshot: ${build.manual}")
    out.println("enum values kept that the pages do not list: ${build.keptValues}")

    val changed = snapshot.entries.mapNotNull { (name, record) ->
        val prevRecord = previous[name] as? JsonObject ?: return@mapNotNull null
        val prevParams = prevRecord["params"]
        val currParams = record.jsonObject["params"]
        if (prevParams != currParams) name else null
    }.sorted()
    out.println("parameter lists that differ from the previous snapshot (${changed.size}):")
    for (name in changed) {
        val prevParams = previous[name]?.jsonObject?.get("params")
        val currParams = snapshot[name]?.jsonObject?.get("params")
        out.println("    $name: $prevParams -> $currParams")
    }

    val registered = readKeptFacts(options.keptFacts, out) ?: return 1
    for (name in build.manual) {
        out.println("    kept entry $name: ${registered.entries[name] ?: "NOT REGISTERED"}")
    }
    for (kept in build.keptValues) {
        val allowed = registered.values[kept.entry]?.get(kept.parameter)
        val state = if (allowed != null && kept.values.all { it in allowed.values }) allowed.reason else "NOT REGISTERED"
        out.println("    kept values ${kept.entry}.${kept.parameter} ${kept.values}: $state")
    }
    // The documentation ahead of the baseline runtime: an API the pages name that the
    // xmake the snapshot is for does not answer for.
    val unknown = runtimePayload?.let { unknownToRuntime(it, apis.keys) }.orEmpty()
    for (name in unknown) {
        out.println("    documented, unknown to the runtime $name: ${registered.unknownToRuntime[name] ?: "NOT REGISTERED"}")
    }
    val unused = unusedRegistrations(build, registered) + registered.unknownToRuntime.keys
        .filter { it !in unknown }
        .sorted()
        .map { "API $it" }
    for (item in unused) {
        out.println("WARNING: registration no longer needed: $item")
    }
    val problems = buildList {
        if (options.strict) {
            if (options.docsCommit == null) add("--strict needs --docs-commit")
            if (runtimePayload == null) add("--strict needs --runtime")
            addAll(unkeptFacts(build, registered))
            addAll(unknown.filter { it !in registered.unknownToRuntime }.map { "documented API the runtime does not name, not registered: $it" })
            addAll(unused)
        }
    }
    if (problems.isNotEmpty()) {
        out.println("the strict run stops for:")
        for (problem in problems) {
            out.println("    $problem")
        }
        return 1
    }

    val documentFields = LinkedHashMap<String, JsonElement>()
    if (baselineVersion != null) {
        documentFields["xmake_version"] = JsonPrimitive(baselineVersion)
    }
    options.docsCommit?.let { documentFields["docs_commit"] = JsonPrimitive(it) }
    documentFields["signatures"] = snapshot

    options.out.parent?.let { Files.createDirectories(it) }
    val rendered = PRETTY_JSON.encodeToString(JsonObject.serializer(), JsonObject(documentFields)) + "\n"
    Files.writeString(options.out, rendered, StandardCharsets.UTF_8)
    out.println("wrote ${snapshot.size} entries to ${options.out}")

    if (runtimePayload != null) {
        reportDrift(runtimePayload, apis.keys, out)
    }
    return 0
}

private fun readPreviousSnapshot(path: Path): PreviousSnapshot {
    if (!Files.exists(path)) {
        return PreviousSnapshot(null, JsonObject(emptyMap()))
    }
    val root = Json.parseToJsonElement(readNormalizedText(path)).jsonObject
    val nested = root["signatures"] as? JsonObject
    return if (nested != null) {
        val version = (root["xmake_version"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        PreviousSnapshot(version, nested)
    } else {
        PreviousSnapshot(null, root)
    }
}

private fun parseArgs(args: Array<String>, out: PrintStream): CliOptions? {
    var docs: String? = null
    var outPath = DEFAULT_SNAPSHOT_PATH
    var previousPath = DEFAULT_SNAPSHOT_PATH
    var runtime: String? = null
    var docsCommit: String? = null
    var strict = false
    var keptFacts: String? = null

    var index = 0
    while (index < args.size) {
        val arg = args[index]
        if (arg == "--strict") {
            strict = true
            index++
            continue
        }
        val eq = arg.indexOf('=')
        val flag: String
        val value: String
        if (eq > 0 && arg.startsWith("--")) {
            flag = arg.substring(0, eq)
            value = arg.substring(eq + 1)
        } else if (arg.startsWith("--")) {
            flag = arg
            if (index + 1 >= args.size) {
                out.println("Missing value for $flag")
                return null
            }
            value = args[++index]
        } else {
            out.println("Unexpected argument: $arg")
            return null
        }
        when (flag) {
            "--docs" -> docs = value
            "--out" -> outPath = value
            "--previous" -> previousPath = value
            "--runtime" -> runtime = value
            "--docs-commit" -> docsCommit = value
            "--kept-facts" -> keptFacts = value
            else -> {
                out.println("Unknown option: $flag")
                return null
            }
        }
        index++
    }

    val docsPath = docs
    if (docsPath.isNullOrBlank()) {
        out.println("Missing required option: --docs")
        return null
    }
    if (docsCommit != null && !COMMIT.matches(docsCommit)) {
        out.println("--docs-commit is not a commit id: $docsCommit")
        return null
    }
    return CliOptions(
        docs = Path.of(docsPath),
        out = Path.of(outPath),
        previous = Path.of(previousPath),
        runtime = runtime?.let(Path::of),
        docsCommit = docsCommit?.lowercase(),
        strict = strict,
        keptFacts = keptFacts?.let(Path::of),
    )
}

/** The kept facts the tool ships with, for a run that names no file. */
private object BundledKeptFacts {
    val json: String?
        get() = javaClass.getResourceAsStream(KEPT_FACTS_RESOURCE)?.use { it.readBytes().decodeToString() }
}

/** The kept facts that are registered, from [path] or from the file bundled with the tool. */
private fun readKeptFacts(path: Path?, out: PrintStream): KeptFacts? {
    val text = when {
        path == null -> BundledKeptFacts.json
        else -> if (Files.exists(path)) readNormalizedText(path) else null
    }
    if (text == null) {
        out.println("Kept facts not found: ${path ?: KEPT_FACTS_RESOURCE}")
        return null
    }
    return runCatching {
        val root = Json.parseToJsonElement(text).jsonObject
        val entries = LinkedHashMap<String, String>()
        for (group in root["entries"]?.jsonArray.orEmpty()) {
            val named = group.jsonObject
            val reason = named.getValue("reason").jsonPrimitive.content
            for (element in named.getValue("names").jsonArray) {
                val name = element.jsonPrimitive.content
                require(entries.put(name, reason) == null) { "entry registered twice: $name" }
            }
        }
        val values = LinkedHashMap<String, MutableMap<String, AllowedValues>>()
        for (group in root["values"]?.jsonArray.orEmpty()) {
            val named = group.jsonObject
            val reason = named.getValue("reason").jsonPrimitive.content
            for ((key, allowed) in named.getValue("of").jsonObject) {
                val entry = values.getOrPut(key.substringBeforeLast('.')) { LinkedHashMap() }
                entry[key.substringAfterLast('.')] = AllowedValues(reason, allowed.jsonArray.map { it.jsonPrimitive.content })
            }
        }
        val unknown = LinkedHashMap<String, String>()
        for (group in root["unknown_to_runtime"]?.jsonArray.orEmpty()) {
            val named = group.jsonObject
            val reason = named.getValue("reason").jsonPrimitive.content
            for (element in named.getValue("names").jsonArray) {
                val name = element.jsonPrimitive.content
                require(unknown.put(name, reason) == null) { "API registered twice: $name" }
            }
        }
        KeptFacts(entries, values, unknown)
    }.getOrElse { error ->
        out.println("Kept facts unreadable: ${error.message}")
        null
    }
}

/** What a strict run refuses: a kept fact the registry does not name. */
private fun unkeptFacts(build: SnapshotBuild, registered: KeptFacts): List<String> = buildList {
    for (name in build.manual.sorted()) {
        if (name !in registered.entries) add("entry no page describes, not registered: $name")
    }
    for (kept in build.keptValues.sortedBy { "${it.entry}.${it.parameter}" }) {
        val allowed = registered.values[kept.entry]?.get(kept.parameter)?.values.orEmpty()
        val unregistered = kept.values.filter { it !in allowed }
        if (unregistered.isNotEmpty()) add("values the pages do not list, not registered: ${kept.entry}.${kept.parameter}: $unregistered")
    }
}

/** What the registry names that this run keeps no more, so that it says only what is true. */
private fun unusedRegistrations(build: SnapshotBuild, registered: KeptFacts): List<String> = buildList {
    val entriesInUse = build.manual.toSet()
    val valuesInUse = build.keptValues.mapTo(HashSet()) { "${it.entry}.${it.parameter}" }
    for (name in registered.entries.keys.sorted()) {
        if (name !in entriesInUse) add("entry $name")
    }
    for ((entry, parameters) in registered.values) {
        for (parameter in parameters.keys.sorted()) {
            if ("$entry.$parameter" !in valuesInUse) add("values $entry.$parameter")
        }
    }
}

private fun readNormalizedText(path: Path): String =
    Files.readString(path, StandardCharsets.UTF_8)
        .replace("\r\n", "\n")
        .replace("\r", "\n")

private fun parseCheckout(
    docsRoot: Path,
    unread: MutableList<String>,
): Pair<Map<String, DocumentedApi>, List<String>> {
    val pagesDir = docsRoot.resolve("docs").resolve("api").resolve("description")
    val pages = if (Files.isDirectory(pagesDir)) {
        Files.list(pagesDir).use { stream ->
            stream.filter { Files.isRegularFile(it) && it.fileName.toString() in PAGE_SCOPE }
                .sorted(
                    compareBy<Path>(
                        { PAGE_SCOPE.getValue(it.fileName.toString()) !in FLAT_SCOPES },
                        { PAGE_SCOPE.getValue(it.fileName.toString()) },
                        { it.fileName.toString() },
                    ),
                )
                .toList()
        }
    } else {
        emptyList()
    }
    if (pages.isEmpty()) {
        error("no pages under $pagesDir")
    }

    val apis = LinkedHashMap<String, DocumentedApi>()
    val notes = mutableListOf<String>()
    for (page in pages) {
        val fileName = page.fileName.toString()
        val scope = PAGE_SCOPE.getValue(fileName)
        for ((name, body) in sections(readNormalizedText(page))) {
            val entry = apis.getOrPut(name) { DocumentedApi() }
            val proto = prototype(body)
            val parsed = if (proto != null) typedPrototype(name, proto, body, unread) else null
            entry.pages[scope] = parsed
            if (parsed == null) {
                notes.add("$fileName: $name: no typed prototype")
                continue
            }
            val tables = valueTables(body).filter { it.size > 1 }
            if (scope in FLAT_SCOPES && tables.isNotEmpty() && parsed.valueParameter != null) {
                val values = LinkedHashSet<String>()
                for (table in tables) {
                    values.addAll(table)
                }
                entry.enums[parsed.valueParameter] = values.toList()
            }
        }
    }
    return apis to notes
}

private fun sections(text: String): List<Pair<String, String>> {
    val matches = SECTION.findAll(text).toList()
    return matches.mapIndexed { index, match ->
        val start = match.range.last + 1
        val end = if (index + 1 < matches.size) matches[index + 1].range.first else text.length
        match.groupValues[1] to text.substring(start, end)
    }
}

private fun prototype(body: String): String? {
    val headingIndex = body.indexOf(PROTOTYPE_HEADING)
    if (headingIndex < 0) return null
    val afterHeading = body.substring(headingIndex + PROTOTYPE_HEADING.length)
    val rest = PROTOTYPE_SPLIT.split(afterHeading, limit = 2)[0]
    val blocks = LUA_BLOCK.findAll(rest).map { it.groupValues[1] }.toList()
    return if (blocks.isNotEmpty()) blocks.joinToString("\n") else null
}

private fun splitTopLevel(text: String): List<String> {
    val parts = mutableListOf<String>()
    var depth = 0
    val current = StringBuilder()
    for (char in text) {
        depth += NESTING[char] ?: 0
        if (char == ',' && depth == 0) {
            parts.add(current.toString())
            current.setLength(0)
        } else {
            current.append(char)
        }
    }
    parts.add(current.toString())
    return parts.map { it.trim() }.filter { it.isNotEmpty() }
}

private fun calls(proto: String): List<Triple<String, List<String>, String>> {
    val found = mutableListOf<Triple<String, List<String>, String>>()
    for (match in CALL_START.findAll(proto)) {
        val argsStart = match.range.last + 1
        var depth = 1
        var index = argsStart
        while (index < proto.length && depth > 0) {
            depth += NESTING[proto[index]] ?: 0
            index++
        }
        if (depth == 0) {
            found.add(
                Triple(
                    match.groupValues[1],
                    splitTopLevel(proto.substring(argsStart, index - 1)),
                    proto.substring(index),
                ),
            )
        }
    }
    return found
}

private fun parseArgument(argument: String, unread: MutableList<String>): ParsedArgument? {
    if (argument == "...") return null
    val colon = argument.indexOf(':')
    val name = if (colon >= 0) argument.substring(0, colon).trim() else argument.trim()
    val typeText = if (colon >= 0) argument.substring(colon + 1).trim() else ""
    val types = TYPE.findAll(typeText).map { it.groupValues[1] }.toList()
    if (colon < 0 || !NAME.matches(name) || types.isEmpty()) {
        unread.add(argument)
        return null
    }
    val callback = types.firstNotNullOfOrNull { CALLBACK_TYPE.find(it) }
    return ParsedArgument(
        name = name,
        type = types.joinToString(" | "),
        callback = callback?.let { splitTopLevel(it.groupValues[1]) },
    )
}

private fun parseOptions(argument: String, unread: MutableList<String>): List<ParsedOption> {
    val options = mutableListOf<ParsedOption>()
    for (item in splitTopLevel(argument.substring(1, argument.length - 1))) {
        val eq = item.indexOf('=')
        val key = if (eq >= 0) item.substring(0, eq).trim() else item.trim()
        val typeText = if (eq >= 0) item.substring(eq + 1).trim() else ""
        if (key == "..." || key == "\$flags") continue
        val flagsTable = typeText == FLAGS_TABLE
        if (eq < 0 || !(flagsTable || (typeText.startsWith("<") && typeText.endsWith(">")))) {
            unread.add(item)
            continue
        }
        val names = if (key == VISIBILITY_KEY) listOf("public", "interface", "private") else listOf(key)
        options.add(
            ParsedOption(
                names = names,
                kind = if (flagsTable) "table" else typeText.substring(1, typeText.length - 1),
                row = key,
            ),
        )
    }
    return options
}

private fun returnsOf(tail: String, unread: MutableList<String>): String? {
    val stated = RETURNS.matchEntire(tail)
    if (stated != null) return stated.groupValues[1]
    if (tail.trimStart().startsWith(":")) {
        unread.add(tail)
    }
    return null
}

private fun parameterRows(body: String): Map<String, String> {
    val headingIndex = body.indexOf(PARAMETER_HEADING)
    if (headingIndex < 0) return emptyMap()
    val rest = body.substring(headingIndex + PARAMETER_HEADING.length)
    val rows = LinkedHashMap<String, String>()
    var started = false

    fun unescaped(text: String): String = text.trim().replace("\\|", "|")

    for (line in rest.split('\n')) {
        if (!line.startsWith("|")) {
            if (started) break
            continue
        }
        started = true
        val content = line.trim().drop(1).removeSuffix("|")
        val cells = UNESCAPED_PIPE.split(content).map(::unescaped)
        if (cells == PARAMETER_TABLE_HEADER || (cells.isNotEmpty() && cells.all { SEPARATOR.matches(it) })) {
            continue
        }
        val parts = UNESCAPED_PIPE.split(content, limit = 2)
        rows[unescaped(parts[0])] = if (parts.size > 1) unescaped(parts[1]) else ""
    }
    return rows
}

private fun summary(body: String): String? =
    SUMMARY.find(body)?.groupValues?.get(1)?.trim()

private fun typedPrototype(
    name: String,
    proto: String,
    body: String,
    unread: MutableList<String>,
): ParsedPrototype? {
    for ((callName, arguments, tail) in calls(proto)) {
        if (callName != name) continue
        val plain = arguments.filter { !it.startsWith("{") }
        val parsed = plain.mapNotNull { parseArgument(it, unread) }
        if (parsed.isEmpty()) continue
        val callbacks = parsed.mapNotNull { it.callback }
        val script = callbacks.isNotEmpty() && SCRIPT_API.containsMatchIn(name)
        val rows = parameterRows(body)
        val parameters = parsed.map { argument ->
            ParsedParameter(
                name = argument.name,
                type = argument.type,
                description = rows[argument.name]?.takeIf { it.isNotEmpty() },
            )
        }
        val options = mutableListOf<ParsedParameter>()
        for (table in arguments.filter { it.startsWith("{") }) {
            for (option in parseOptions(table, unread)) {
                val description = rows[option.row]?.takeIf { it.isNotEmpty() }
                for (optionName in option.names) {
                    options.add(ParsedParameter(optionName, option.kind, description))
                }
            }
        }
        return ParsedPrototype(
            params = if (script) callbacks.last() else parsed.map { it.name },
            valueParameter = if (script) null else parsed[0].name,
            parameters = parameters,
            options = options,
            summary = summary(body)?.takeIf { it.isNotEmpty() },
            returns = returnsOf(tail, unread)?.takeIf { it.isNotEmpty() },
        )
    }
    return null
}

private fun valueTables(body: String): List<List<String>> {
    val tables = mutableListOf<MutableList<String>>()
    var current: MutableList<String>? = null
    for (line in body.split('\n')) {
        if (!line.startsWith("|")) {
            current = null
            continue
        }
        val cells = line.trim().trim('|').split('|').map { it.trim() }
        if (current == null) {
            if (cells.isNotEmpty() && cells[0].lowercase() == "value") {
                current = mutableListOf()
                tables.add(current)
            }
            continue
        }
        if (cells.isNotEmpty() && cells.filter { it.isNotEmpty() }.all { SEPARATOR.matches(it) }) {
            continue
        }
        current.add(cells[0].trim('`', ' '))
    }
    return tables.map { values -> values.filter { it.isNotEmpty() } }
}

private fun described(
    parsed: ParsedPrototype,
    enums: Map<String, List<String>> = emptyMap(),
    origin: String = DOCS,
): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["origin"] = JsonPrimitive(origin)
    fields["params"] = JsonArray(parsed.params.map(::JsonPrimitive))
    parsed.summary?.let { fields["summary"] = JsonPrimitive(it) }
    if (parsed.parameters.isNotEmpty()) {
        fields["parameters"] = JsonArray(parsed.parameters.map(::parameterJson))
    }
    if (parsed.options.isNotEmpty()) {
        fields["options"] = JsonArray(parsed.options.map(::parameterJson))
    }
    parsed.returns?.let { fields["returns"] = JsonPrimitive(it) }
    if (enums.isNotEmpty()) {
        fields["enums"] = JsonObject(
            enums.mapValues { (_, values) -> JsonArray(values.map(::JsonPrimitive)) },
        )
    }
    return JsonObject(fields)
}

private fun parameterJson(parameter: ParsedParameter): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["name"] = JsonPrimitive(parameter.name)
    fields["type"] = JsonPrimitive(parameter.type)
    parameter.description?.let { fields["description"] = JsonPrimitive(it) }
    return JsonObject(fields)
}

/** A scope page section named like its scope () names the scope entry that the
 *  scope-less key already describes; it is not a member API of that scope. */
private fun isScopeSelfKey(key: String): Boolean {
    val dot = key.lastIndexOf('.')
    return dot > 0 && key.substring(0, dot) == key.substring(dot + 1)
}

private fun buildSnapshot(apis: Map<String, DocumentedApi>, previous: JsonObject): SnapshotBuild {
    val snapshot = LinkedHashMap<String, JsonObject>()
    val keptValues = mutableListOf<KeptValues>()
    val manual = mutableListOf<String>()
    val moved = HashSet<String>()

    /** The values the pages list for the entry, after the ones of the previous snapshot that
     *  the pages leave out. A parameter the pages no longer list keeps its values too; each
     *  value kept is reported, and a strict run wants it registered. */
    fun mergedEnums(name: String, documented: Map<String, List<String>>): Map<String, List<String>> {
        val previousEnums = (previous[name] as? JsonObject)?.get("enums") as? JsonObject
        val merged = LinkedHashMap<String, List<String>>()
        for ((parameter, element) in previousEnums.orEmpty()) {
            val before = element.jsonArray.map { it.jsonPrimitive.content }
            val current = documented[parameter]
            val extra = before.filter { it !in current.orEmpty() }
            if (extra.isNotEmpty()) keptValues += KeptValues(name, parameter, extra)
            if (current != null || before.isNotEmpty()) merged[parameter] = current.orEmpty() + extra
        }
        for ((parameter, values) in documented) {
            if (parameter !in merged) merged[parameter] = values
        }
        return merged.mapValues { (_, values) -> values.distinct() }.filterValues { it.isNotEmpty() }
    }

    for (name in apis.keys.sorted()) {
        val entry = apis.getValue(name)
        val flat = entry.pages["target"] ?: entry.pages["root"]
        val previousRecord = previous[name] as? JsonObject
        if (flat != null) {
            val keptBefore = keptValues.size
            val enums = mergedEnums(name, entry.enums)
            snapshot[name] = described(flat, enums, if (keptValues.size > keptBefore) KEPT else DOCS)
        } else if (previousRecord != null && SCOPE_API.containsMatchIn(name)) {
            snapshot["target.$name"] = kept(previousRecord)
            moved.add(name)
            manual.add("target.$name")
        }
        for (scope in SCOPED) {
            val scoped = entry.pages[scope]
            if (scoped != null && scope != name && (scope != "rule" || scoped.params != (flat ?: scoped).params)) {
                snapshot["$scope.$name"] = described(scoped)
            }
        }
    }

    for ((key, element) in previous) {
        if (key !in snapshot && key !in moved && element is JsonObject && !isScopeSelfKey(key)) {
            snapshot[key] = kept(element)
            manual.add(key)
        }
    }

    val sorted = LinkedHashMap<String, JsonObject>()
    for (key in snapshot.keys.sorted()) {
        sorted[key] = snapshot.getValue(key)
    }
    return SnapshotBuild(
        snapshot = JsonObject(sorted),
        keptValues = keptValues.sortedWith(compareBy({ it.entry }, { it.parameter })),
        manual = manual.sorted(),
    )
}

/** A record the previous snapshot states and no page does now. */
private fun kept(record: JsonObject): JsonObject =
    JsonObject(linkedMapOf("origin" to JsonPrimitive(MANUAL)) + record.filterKeys { it != "origin" })

private fun loadRuntimePayload(text: String): JsonObject {
    val marker = "DUMP_V2_LEN "
    val start = text.indexOf(marker)
    if (start < 0) {
        return Json.parseToJsonElement(text).jsonObject
    }
    val newline = text.indexOf('\n', start)
    require(newline >= 0) { "Malformed DUMP_V2_LEN frame" }
    val rest = text.substring(newline + 1)
    val lineEnd = rest.indexOf('\n')
    val jsonText = if (lineEnd < 0) rest else rest.substring(0, lineEnd)
    return Json.parseToJsonElement(jsonText).jsonObject
}

private fun reportDrift(payload: JsonObject, documented: Set<String>, out: PrintStream) {
    val types = runtimeApiNames(payload)

    val version = (payload["xmake_version"] as? JsonPrimitive)?.content ?: "?"
    out.println("\ndrift against runtime $version")
    out.println("  runtime API names: ${types.size} | documented (project DSL): ${documented.size}")
    out.println("  documented but unknown to the runtime: ${unknownToRuntime(payload, documented)}")
    val byType = LinkedHashMap<String, MutableList<String>>()
    for (name in (types.keys - documented).sorted()) {
        for (apiType in types.getValue(name)) {
            byType.getOrPut(apiType) { mutableListOf() }.add(name)
        }
    }
    for (apiType in byType.keys.sorted()) {
        val names = byType.getValue(apiType)
        out.println("  runtime-only $apiType (${names.size}): $names")
    }
}

/** The API names the runtime answers for, each with the xmake types registered for it. */
private fun runtimeApiNames(payload: JsonObject): Map<String, MutableSet<String>> {
    val types = LinkedHashMap<String, MutableSet<String>>()
    val scopes = HashSet<String>()
    val registrations = payload["runtime_api_registrations"] as? JsonArray
    if (registrations != null) {
        for (element in registrations) {
            val registration = element.jsonObject
            val fullName = registration.getValue("name").jsonPrimitive.content
            val dot = fullName.lastIndexOf('.')
            val scope = if (dot >= 0) fullName.substring(0, dot) else ""
            val api = if (dot >= 0) fullName.substring(dot + 1) else fullName
            if (scope.isNotEmpty()) {
                scopes.add(scope)
            }
            types.getOrPut(api) { LinkedHashSet() }
                .add(registration.getValue("api_type").jsonPrimitive.content)
        }
    }
    val builtinApis = (payload["apis"] as? JsonObject)?.get("description_builtin_apis") as? JsonArray
    if (builtinApis != null) {
        for (element in builtinApis) {
            types.getOrPut(element.jsonPrimitive.content) { LinkedHashSet() }
        }
    }
    for (scope in scopes.sorted()) {
        for (entry in listOf(scope, "${scope}_end", "namespace", "namespace_end")) {
            types.getOrPut(entry) { LinkedHashSet() }.add("scope")
        }
    }
    return types
}

/** The documented API names the baseline runtime answers for by none of its lists. */
private fun unknownToRuntime(payload: JsonObject, documented: Set<String>): List<String> =
    (documented - runtimeApiNames(payload).keys).sorted()
