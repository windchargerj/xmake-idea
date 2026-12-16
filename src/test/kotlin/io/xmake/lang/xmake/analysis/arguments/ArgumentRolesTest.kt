package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.XMAKE_APIS_FIXTURE_NAME
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.project.language.XMakeApiDumpExporter
import io.xmake.project.language.XMakeApiValueCheck
import io.xmake.project.language.XMakeCatalogDecodeResult
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Check argument roles against the registrations and value checkers recorded from xmake 3.1.2. */
class ArgumentRolesTest : XMakeTestCase() {

    private val registered: Map<String, String> =
        (fixture(TYPED_REGISTRY_FIXTURE) as JsonObject)
            .getValue("registrations")
            .jsonObject
            .mapValues { (_, type) -> (type as JsonPrimitive).content }

    fun testOnlyVariadicRolesRepeat() {
        assertEquals(ArgumentRole.MODULE_PATH, ArgumentRoles.roleAt("import", 0))
        assertEquals(ArgumentRole.NONE, ArgumentRoles.roleAt("import", 1))
        assertEquals(ArgumentRole.MODULE_PATH, ArgumentRoles.roleAt("add_imports", 2))
        assertEquals(ArgumentRole.NONE, ArgumentRoles.roleAt("set_toolset", 0))
        assertEquals(ArgumentRole.TOOL_NAME, ArgumentRoles.roleAt("set_toolset", 1))
        assertEquals(ArgumentRole.NONE, ArgumentRoles.roleAt("set_toolset", 2))
    }

    fun testDependencyRoleFollowsTheEnclosingScope() {
        assertEquals(ArgumentRole.TARGET_NAME, ArgumentRoles.roleAt("add_deps", 0, "target"))
        assertEquals(ArgumentRole.OPTION_NAME, ArgumentRoles.roleAt("add_deps", 0, "option"))
        assertEquals(ArgumentRole.NONE, ArgumentRoles.roleAt("add_deps", 0))
    }

    fun testPropertyRolesMatchRegisteredApiTypes() {
        val problems = ArgumentRoles.properties.flatMap { property ->
            val apis = WRITING_ACTIONS.map { action -> "${action}_$property" }
            val found = registered.filterKeys { name -> apis.any(name::endsWith) }
            if (found.isEmpty()) {
                listOf("$property: no xmake API writes it")
            } else {
                val expected = if (property in KEY_VALUE_PROPERTIES) "keyvalues" else "values"
                found.filterValues { it != expected }
                    .map { (name, type) -> "$name is $type, the table assumes $expected" }
            }
        }

        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    fun testEveryRootApiOfTheTableIsExportedByXmake() {
        val exported = listOf("description_builtin_apis", "script_builtin_apis").flatMap { key ->
            (fixture(XMAKE_APIS_FIXTURE_NAME).jsonObject.getValue(key) as JsonArray).map { (it as JsonPrimitive).content }
        }

        ArgumentRoles.rootApis.forEach { name ->
            assertTrue("xmake does not export $name", name in exported)
        }
    }

    fun testEveryApiThatNamesADeclaredEntityIsExportedByXmake() {
        val exported = listOf("description_scope_apis", "description_builtin_apis").flatMap { key ->
            (fixture(XMAKE_APIS_FIXTURE_NAME).jsonObject.getValue(key) as JsonArray)
                .map { (it as JsonPrimitive).content.substringAfterLast('.') }
        }

        XMakeDeclarations.referenceApis.forEach { name ->
            assertTrue("xmake does not export $name", name in exported)
        }
    }

    fun testTheTableHoldsAPropertyXmakeNamesTheValuesOfOnlyWhereItAddsToTheDocs() {
        val namedByXmake = realChecks.map { it.api }.toSet() + PROPERTIES_THE_DOCS_LIST_VALUES_FOR

        // `warnings` takes several values where the docs type it `string`;
        // `toolset` stays for its second argument, the tools a tool name is bound to.
        assertEquals(setOf("warnings", "toolset"), namedByXmake.intersect(ArgumentRoles.properties))
    }

    fun testTheCheckerValuesOfXmake312() {
        val check = { scope: String, api: String -> realChecks.single { it.scope == scope && it.api == api } }

        assertEquals(
            listOf("binary", "headeronly", "moduleonly", "object", "phony", "shared", "static"),
            check("target", "kind").values,
        )
        // The spellings the checker derives: `c++17` and `gnu99` are accepted, `c++` is not.
        assertEquals(54, check("target", "languages").values.size)
        assertTrue(check("target", "languages").values.containsAll(listOf("c++17", "gnu99", "cxx26", "c++latest", "gnuxxlatest")))
        assertEquals(listOf("edit", "embed"), check("target", "symbols").windowsClValues)
        assertEquals(listOf("addon", "binary", "library", "plugin", "template", "toolchain"), check("package", "kind").values)
    }

    fun testValuesTheDocumentationListsButXmakeRejects() {
        val rejected = realChecks.filter { it.scope == "target" }.flatMap { check ->
            ApiSignatures.documentedValues("set_${check.api}", "target", 0, DocumentedSignatures.baselineVersion)?.values.orEmpty()
                .filterNot { it in check.values + check.windowsClValues }
                .map { "${check.api}: $it" }
        }.sorted()

        // `encodings: gb2312` was a value kept from an earlier page: xmake accepts
        // `source:gb2312` and `target:gb2312`, and the snapshot dropped it.
        assertEquals(listOf("symbols: debug, edit", "symbols: debug, embed"), rejected)
    }

    fun testTheDocumentedEnumValuesTheRuntimeDumpDoesNotList() {
        val dump = (XMakeApiDumpExporter.decodeXMakeApiDumpPayload(File(testDataPath, FULL_DUMP_FIXTURE).readText())
            as XMakeCatalogDecodeResult.Success).value
        val checksByApi = dump.apiValueChecks.groupBy { it.api }.mapValues { (_, checks) ->
            checks.flatMap { it.values + it.windowsClValues }.toSet()
        }
        val signatures = (Json.Default.parseToJsonElement(
            requireNotNull(javaClass.getResourceAsStream("/scripts/xmake-api-docs-signatures.json"))
                .readBytes()
                .decodeToString(),
        ) as JsonObject).getValue("signatures").jsonObject

        val checkedApis = mutableListOf<String>()
        val absentByApi = linkedMapOf<String, List<String>>()
        for ((api, entry) in signatures.entries.sortedBy { it.key }) {
            val enums = entry.jsonObject["enums"]?.jsonObject ?: continue
            checkedApis.add(api)
            val property = ArgumentRoles.propertyOf(api) ?: api
            val runtimeValues: Set<String> = when {
                property in checksByApi -> checksByApi.getValue(property)
                property == "runtimes" -> dump.runtimes.toSet()
                property == "toolset" -> dump.tools.toSet()
                else -> error("No runtime value source mapped for documented enum $api")
            }
            val documentedValues = enums.values.flatMap { values -> values.jsonArray.map { it.jsonPrimitive.content } }
            val absent = documentedValues.filterNot { it in runtimeValues }.sorted()
            if (absent.isNotEmpty()) {
                absentByApi[api] = absent
            }
        }

        assertEquals(PROPERTIES_THE_DOCS_LIST_VALUES_FOR.map { "set_$it" }.sorted(), checkedApis)
        // Pin the exact values xmake-docs lists that are absent from xmake 3.1.2's runtime dump:
        // - set_runtimes: legacy Android NDK runtimes not declared by installed toolchains
        // - set_symbols: combined strings `"debug, edit"` / `"debug, embed"` rather than separate args
        // - set_toolset: arg 0 lists toolkinds (`as`, `mm`, ...), whereas `value_enumerations.tools` lists concrete tool scripts
        assertEquals(
            mapOf(
                "set_runtimes" to listOf("gnustl_shared", "gnustl_static", "stlport_static"),
                "set_symbols" to listOf("debug, edit", "debug, embed"),
                "set_toolset" to listOf("as", "dc", "fc", "gc", "mm", "mxx", "sc", "sh", "strip"),
            ),
            absentByApi,
        )
    }

    private val realChecks: List<XMakeApiValueCheck> by lazy {
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(File(testDataPath, VALUE_CHECKS_FIXTURE).readText())
        (result as XMakeCatalogDecodeResult.Success).value.apiValueChecks
    }

    private fun fixture(name: String) =
        Json.Default.parseToJsonElement(File(testDataPath, name).readText())

    private companion object {
        const val TYPED_REGISTRY_FIXTURE = "xmake_api_types_v3_1_2.json"
        const val VALUE_CHECKS_FIXTURE = "xmake_api_value_checks_v3_1_2.json"
        const val FULL_DUMP_FIXTURE = "xmake_api_dump_v2_v3_1_2.json"
        val WRITING_ACTIONS = listOf("set", "add", "del", "remove")
        val KEY_VALUE_PROPERTIES = setOf("policy", "toolset")
        /** Pinned by `XMakeArgumentValueCompletionTest.testEveryValueTheDocumentationListsIsOffered`. */
        val PROPERTIES_THE_DOCS_LIST_VALUES_FOR = setOf(
            "encodings", "exceptions", "fpmodels", "kind", "languages", "optimize", "runtimes",
            "strip", "symbols", "toolset", "warnings",
        )
    }
}
