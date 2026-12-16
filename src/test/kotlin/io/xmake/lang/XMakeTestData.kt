package io.xmake.lang

import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakePolicies
import kotlinx.serialization.json.Json
import java.io.File

internal object XMakeTestData {
    private val json = Json { ignoreUnknownKeys = true }
    private val apiExport by lazy { text(XMAKE_APIS_FIXTURE_NAME) }

    val directoryPath: String by lazy {
        val resource = requireNotNull(javaClass.getResource("/testData")) { "Missing testData directory" }
        File(resource.toURI()).absolutePath
    }

    fun text(name: String): String =
        requireNotNull(javaClass.getResource("/testData/$name")) { "Missing Xmake test fixture: $name" }.readText()

    /** Each caller owns the decoded collections, including those retained by a data class copy. */
    fun apis(): XMakeApis = json.decodeFromString(apiExport)

    fun policies(): XMakePolicies = json.decodeFromString(text(XMAKE_POLICIES_FIXTURE_NAME))
}
