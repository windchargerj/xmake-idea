package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase
import io.xmake.project.language.XMakeApiDumpExporter
import io.xmake.project.language.XMakeCatalogDecodeResult
import java.io.File

class XMakeRuntimeValueCompletionTest : XMakeTestCase() {

    private val runtime by lazy {
        val payload = File(testDataPath, "xmake_api_dump_v2_v3_1_2.json").readText()
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(payload)
        // Use the recorded interpreter, without the recording machine's installation or project paths.
        (result as XMakeCatalogDecodeResult.Success).value.copy(installLayout = null, descriptionFiles = emptyList())
    }

    override fun setUp() {
        super.setUp()
        publishXMakeApis(runtime)
    }

    fun testRegisteredSettersAndAddersOfferExactlyTheValuesOfTheirScope() {
        val registered = runtime.runtimeApiRegistrations.mapTo(hashSetOf()) { it.name }
        assertTrue("No checkers in the Xmake 3.1.2 recording", runtime.apiValueChecks.isNotEmpty())
        for (check in runtime.apiValueChecks) {
            val scope = check.scope
            val property = check.api
            val writers = listOf("set_$property", "add_$property").filter { "$scope.$it" in registered }
            assertTrue("No registered writer for $scope.$property", writers.isNotEmpty())
            val expected = (check.values + check.windowsClValues).toSet()
            assertTrue("No recorded values for $scope.$property", expected.isNotEmpty())

            for (api in writers) {
                code {
                    """
                    $scope("demo")
                        $api("<caret>")
                    ${scope}_end()
                    """
                }.completion {
                    assertEquals("$scope.$api", expected, items.toSet())
                }
            }
        }
    }

    fun testTopLevelSetKindUsesTargetKinds() {
        code { """set_kind("<caret>")""" }.completion {
            shows("binary", "static", "shared")
            hides("library", "addon")
        }
    }

    fun testWindowsClSymbolCanBeInserted() {
        code { targetBlock(body = """set_symbols("ed<caret>")""") }.completionInsertion {
            documentContains("""set_symbols("edit")""")
        }
    }

    fun testToolchainRuntimesExcludeObsoleteDocumentedValues() {
        code { targetBlock(body = """set_runtimes("<caret>")""") }.completion {
            shows("MT", "MD")
            hides("gnustl_static", "stlport_static")
        }
    }

    fun testPlatformSetterInsertsPlatformName() {
        code { targetBlock(body = """set_plat("win<caret>")""") }.completionInsertion {
            documentContains("""set_plat("windows")""")
        }
    }

    fun testPlatformPredicateUsesTheSamePlatforms() {
        code { """is_plat("lin<caret>")""" }.completionInsertion {
            documentIs("""is_plat("linux")""")
        }
    }

    fun testArchitecturePrefixFiltersArchitectures() {
        code { targetBlock(body = """set_arch("x86<caret>")""") }.completion {
            shows("x86_64", "x86")
            hides("arm64")
        }
    }

    fun testDefaultModeInsertsBuildMode() {
        code { """set_defaultmode("de<caret>")""" }.completionInsertion {
            documentIs("""set_defaultmode("debug")""")
        }
    }

    fun testToolchainsIncludeCompilerVariants() {
        code { targetBlock(body = """set_toolchains("cla<caret>")""") }.completion {
            shows("clang", "clang-cl")
            hides("gcc")
        }
    }

    fun testSecondToolsetArgumentNamesATool() {
        code { targetBlock(body = """set_toolset("cc", "gc<caret>")""") }.completionInsertion(select = "gcc") {
            documentContains("""set_toolset("cc", "gcc")""")
            caretAfterFirst("gcc")
        }
    }
}
