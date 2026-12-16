package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.util.Version
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiOrigin
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class DocumentedParameter(
    val name: String,
    val type: String? = null,
    val description: String? = null,
)

/**
 * Snapshot entry from xmake-docs. For hooks, [params] lists the callback's arguments
 * while [parameters] describes the hook itself. [options] describes the trailing table.
 */
@Serializable
data class DocumentedSignature(
    val params: List<String> = emptyList(),
    val enums: Map<String, List<String>> = emptyMap(),
    val parameters: List<DocumentedParameter> = emptyList(),
    val options: List<DocumentedParameter> = emptyList(),
    val summary: String? = null,
    val returns: String? = null,
)

@Serializable
private data class SignatureSnapshot(
    @SerialName("xmake_version")
    val xmakeVersion: String? = null,
    val signatures: Map<String, DocumentedSignature> = emptyMap(),
)

/** Bundled xmake-docs signatures, independent of the installed runtime. */
object DocumentedSignatures {

    private const val RESOURCE = "/scripts/xmake-api-docs-signatures.json"
    private val VERSION_PATTERN = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:[+\-].*)?$""")

    private val json = Json { ignoreUnknownKeys = true }

    private val snapshot by lazy(::load)

    val baselineVersion: String?
        get() = snapshot.xmakeVersion

    fun isAtLeastBaseline(installedVersion: String?): Boolean =
        isVersionAtLeast(installedVersion, baselineVersion)

    /** A kind of fact the docs snapshot states about a call. */
    enum class Fact { PARAMETER, VALUE }

    // Hints only need the setting. Inserted values and option keys also need a compatible runtime.
    fun allowed(fact: Fact, installedVersion: String?): Boolean = when (fact) {
        Fact.PARAMETER -> SignatureSettings.documentedCalls
        Fact.VALUE -> SignatureSettings.documentedCalls && isAtLeastBaseline(installedVersion)
    }

    fun optionsFor(name: String, scope: String?, installedVersion: String?): List<DocumentedParameter> =
        if (allowed(Fact.VALUE, installedVersion)) forName(name, scope)?.options.orEmpty() else emptyList()

    internal fun isVersionAtLeast(installedVersion: String?, baselineVersion: String?): Boolean {
        val installed = parseMajorMinorPatch(installedVersion) ?: return false
        val baseline = parseMajorMinorPatch(baselineVersion) ?: return false
        return installed >= baseline
    }

    fun forName(name: String): DocumentedSignature? =
        snapshot.signatures[name]

    /** Prefer a scoped hook such as toolchain.on_load over the generic on_load. */
    fun entriesFor(name: String, scope: String?): List<DocumentedSignature> =
        listOfNotNull(scope?.let { forName("$it.$name") }, forName(name))

    fun forName(name: String, scope: String?): DocumentedSignature? = entriesFor(name, scope).firstOrNull()

    fun forApi(api: ApiModel): DocumentedSignature? = when (api.origin) {
        ApiOrigin.XMAKE -> forName(api.fullName) ?: forName(api.name)
        ApiOrigin.LUA_SOURCE -> null
    }

    private fun parseMajorMinorPatch(version: String?): Version? {
        val trimmed = version?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = VERSION_PATTERN.matchEntire(trimmed) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].toIntOrNull() ?: return null
        return Version(major, minor, patch)
    }

    private fun load(): SignatureSnapshot {
        val stream = DocumentedSignatures::class.java.getResourceAsStream(RESOURCE)
        if (stream == null) {
            logger<DocumentedSignatures>().warn("Missing docs signatures resource $RESOURCE")
            return SignatureSnapshot()
        }
        return stream.use { input ->
            runCatching {
                json.decodeFromString<SignatureSnapshot>(input.readBytes().decodeToString())
            }.getOrElse { error ->
                logger<DocumentedSignatures>().warn(
                    "Docs signatures resource unreadable: ${error.message}",
                )
                SignatureSnapshot()
            }
        }
    }
}
