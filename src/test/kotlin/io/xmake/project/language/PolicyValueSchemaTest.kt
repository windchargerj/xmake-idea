package io.xmake.project.language

import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

class PolicyValueSchemaTest {

    @Test
    fun testParsePolicyWithBooleanDefault() {
        val policies = decodePolicies("""[{"name": "check.auto_ignore_flags", "description": "desc", "default": true}]""")
        assertEquals(1, policies.size)
        assertEquals("check.auto_ignore_flags", policies[0].name)
        assertEquals(JsonPrimitive(true), policies[0].defaultValue)
    }

    @Test
    fun testParsePolicyWithStringDefault() {
        val policies = decodePolicies("""[{"name": "compatibility.version", "description": "desc", "default": "3.0"}]""")
        assertEquals(1, policies.size)
        assertEquals("compatibility.version", policies[0].name)
        assertEquals(JsonPrimitive("3.0"), policies[0].defaultValue)
    }

    @Test
    fun testParsePolicyWithNumberDefault() {
        val policies = decodePolicies("""[{"name": "build.warning", "description": "desc", "default": 42}]""")
        assertEquals(1, policies.size)
        assertEquals("build.warning", policies[0].name)
        assertEquals(JsonPrimitive(42), policies[0].defaultValue)
    }

    @Test
    fun testParsePolicyWithoutDefault() {
        val policies = decodePolicies("""[{"name": "windows.long_path_limit", "description": "Enable long path support"}]""")
        assertEquals(1, policies.size)
        assertNull(policies[0].defaultValue)
    }

    @Test
    fun testParsePolicyWithNullDefault() {
        val policies = decodePolicies("""[{"name": "some.policy", "description": "desc", "default": null}]""")
        assertEquals(1, policies.size)
        assertNull(policies[0].defaultValue)
    }

    @Test
    fun testParseMultiplePolicies() {
        val policies = decodePolicies(
            """
            [
              {"name": "check.auto_ignore_flags", "default": true},
              {"name": "compatibility.version", "default": "3.0"},
              {"name": "build.warning", "default": 1},
              {"name": "windows.long_path_limit"}
            ]
            """.trimIndent()
        )
        assertEquals(4, policies.size)
        assertEquals(listOf("check.auto_ignore_flags", "compatibility.version", "build.warning", "windows.long_path_limit"),
            policies.map { it.name })
    }

    @Test
    fun testParsePolicyPreservesDescription() {
        val policies = decodePolicies("""[{"name": "a.policy", "description": "This does something important"}]""")
        assertEquals(1, policies.size)
        assertEquals("This does something important", policies[0].description)
    }

    @Test
    fun testParseEmptyPolicyArray() {
        assertEquals(0, decodePolicies("[]").size)
    }

    @Test
    fun testParsePoliciesOfAnotherShapeFailsTheDump() {
        assertFailureKind(XMakeCatalogRefreshFailureKind.SCHEMA, """{"name": "a.policy"}""")
    }

    @Test
    fun testParsePoliciesToleratesFieldsOfANewerDump() {
        val policies = decodePolicies("""[{"name": "a.policy", "unknown_field": 123}]""")
        assertEquals(listOf("a.policy"), policies.map { it.name })
    }

    private fun assertFailureKind(kind: XMakeCatalogRefreshFailureKind, policies: String) {
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(dumpWith(policies))
        assertTrue(result.toString(), result is XMakeCatalogDecodeResult.Failure)
        assertEquals(kind, (result as XMakeCatalogDecodeResult.Failure).kind)
    }

    private fun decodePolicies(policies: String): XMakePolicies =
        requireNotNull(
            (XMakeApiDumpExporter.decodeXMakeApiDumpPayload(dumpWith(policies)) as XMakeCatalogDecodeResult.Success).value.policies,
        )

    private fun dumpWith(policies: String): String =
        """{"schema_version": 2, "policies": $policies}"""
}
