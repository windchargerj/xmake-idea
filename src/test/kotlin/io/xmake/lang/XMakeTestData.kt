package io.xmake.lang

import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakePolicies
import kotlinx.serialization.json.Json

internal object XMakeTestData {
    private val json = Json { ignoreUnknownKeys = true }

    fun text(name: String): String =
        requireNotNull(javaClass.getResource("/testData/$name")) { "Missing Xmake test fixture: $name" }.readText()

    /** The original export, before the editor supplies a version and project load status. */
    fun apis(): XMakeApis = json.decodeFromString(text(XMAKE_APIS_FIXTURE_NAME))

    fun policies(): XMakePolicies = json.decodeFromString(text(XMAKE_POLICIES_FIXTURE_NAME))
}
