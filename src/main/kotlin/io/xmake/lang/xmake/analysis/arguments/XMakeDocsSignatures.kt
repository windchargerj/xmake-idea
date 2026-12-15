package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Version
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.xmakeCatalogSource
import java.util.concurrent.atomic.AtomicReference
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One parameter of a documented call: its name, the type its prototype states
 *  (`string`, `string|array`, `function (target)`) and the description the
 *  parameter table gives. */
@Serializable
data class XMakeDocsParameter(
    val name: String,
    val type: String? = null,
    val description: String? = null,
)

/** A call transcribed from xmake-docs into the snapshot
 *  `scripts/xmake-api-docs-signatures.json`, by `:tools:xmake-docs-snapshot`.
 *  `params` are the names the plugin inserts; for a script API they are the
 *  callback's parameters. `enums` carries the documented values of string
 *  arguments (e.g. set_kind). `options` are the keys of the trailing table a
 *  call takes, `add_requires(packages, {optional = <boolean>})`. */
@Serializable
data class XMakeDocsSignature(
    val params: List<String> = emptyList(),
    val enums: Map<String, List<String>> = emptyMap(),
    val parameters: List<XMakeDocsParameter> = emptyList(),
    val options: List<XMakeDocsParameter> = emptyList(),
    val summary: String? = null,
    val returns: String? = null,
)

@Serializable
private data class XMakeDocsSnapshot(
    @SerialName("xmake_version")
    val xmakeVersion: String? = null,
    val signatures: Map<String, XMakeDocsSignature> = emptyMap(),
)

/** Lookup facade over the docs snapshot, keyed by API name. A hook whose
 *  receiver is not the target is keyed `scope.hook` instead (`toolchain.on_load`).
 *  Runtime signatures (dump v2) cover instance methods and builtin modules; this
 *  covers the scope APIs the runtime cannot introspect
 *  (see docs/validation/completion-deep-dive.md §6.4). */
object XMakeDocsSignatures {

    private const val RESOURCE = "/scripts/xmake-api-docs-signatures.json"
    private val VERSION_PATTERN = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:[+\-].*)?$""")

    private val json = Json { ignoreUnknownKeys = true }

    private val snapshot = AtomicReference<XMakeDocsSnapshot?>(null)

    val baselineVersion: String?
        get() = ensureLoaded().xmakeVersion

    fun isAtLeastBaseline(installedVersion: String?): Boolean =
        isVersionAtLeast(installedVersion, baselineVersion)

    /** A kind of fact the docs snapshot states about a call. */
    enum class Fact { PARAMETER, VALUE }

    /** Whether a documented fact may answer for the installed xmake. One rule for each kind.
     *  A parameter's name is a hint, so the switch for the documented calls alone decides it.
     *  A documented value, or the key of a trailing table, is written into the script, so it
     *  also needs an xmake at least as new as the snapshot. A version that cannot be read counts
     *  as older, the same way for both: the names stay and the values go. */
    fun allowed(fact: Fact, installedVersion: String?): Boolean = when (fact) {
        Fact.PARAMETER -> XMakeExperimentalSwitches.documentedCalls
        Fact.VALUE -> XMakeExperimentalSwitches.documentedCalls && isAtLeastBaseline(installedVersion)
    }

    fun installedXMakeVersion(project: Project): String? =
        (project.xmakeCatalogSource.apiCatalog() as? CatalogSnapshot.Ready)
            ?.value?.environment?.xmakeVersion

    /** The keys of the trailing table a call takes; none when the documented call shapes are
     *  switched off or the installed xmake is older than the snapshot. */
    fun optionsFor(name: String, scope: String?, installedVersion: String?): List<XMakeDocsParameter> =
        if (allowed(Fact.VALUE, installedVersion)) forName(name, scope)?.options.orEmpty() else emptyList()

    internal fun isVersionAtLeast(installedVersion: String?, baselineVersion: String?): Boolean {
        val installed = parseMajorMinorPatch(installedVersion) ?: return false
        val baseline = parseMajorMinorPatch(baselineVersion) ?: return false
        return installed >= baseline
    }

    fun forName(name: String): XMakeDocsSignature? =
        ensureLoaded().signatures[name]

    /** The entries that describe the API [name] stands for in [scope], the one xmake-docs
     *  names for that scope first (`toolchain.on_load`), then the scope-less one every
     *  scope falls back to. */
    fun entriesFor(name: String, scope: String?): List<XMakeDocsSignature> =
        listOfNotNull(scope?.let { forName("$it.$name") }, forName(name))

    /** The entry that describes the API [name] stands for in [scope]; see [entriesFor]. */
    fun forName(name: String, scope: String?): XMakeDocsSignature? = entriesFor(name, scope).firstOrNull()

    /** The entry that describes [api]: the one named like it, else the scope-less one. */
    fun forApi(api: ApiModel): XMakeDocsSignature? =
        forName(api.fullName) ?: forName(api.name)

    private fun parseMajorMinorPatch(version: String?): Version? {
        val trimmed = version?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = VERSION_PATTERN.matchEntire(trimmed) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].toIntOrNull() ?: return null
        return Version(major, minor, patch)
    }

    private fun ensureLoaded(): XMakeDocsSnapshot {
        snapshot.get()?.let { return it }
        synchronized(this) {
            snapshot.get()?.let { return it }
            return load().also(snapshot::set)
        }
    }

    private fun load(): XMakeDocsSnapshot {
        val stream = XMakeDocsSignatures::class.java.getResourceAsStream(RESOURCE)
        if (stream == null) {
            logger<XMakeDocsSignatures>().warn("Missing docs signatures resource $RESOURCE")
            return XMakeDocsSnapshot()
        }
        return stream.use { input ->
            runCatching {
                json.decodeFromString<XMakeDocsSnapshot>(input.readBytes().decodeToString())
            }.getOrElse { error ->
                logger<XMakeDocsSignatures>().warn(
                    "Docs signatures resource unreadable: ${error.message}",
                )
                XMakeDocsSnapshot()
            }
        }
    }
}
