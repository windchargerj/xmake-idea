package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase
import io.xmake.project.language.XMakeApiValueCheck
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class XMakeArgumentValueCompletionTest : XMakeTestCase() {

    fun testQuotedArgumentOffersValuesWithoutLuaIdentifiers() {
        code { targetBlock(body = """set_kind("<caret>")""") }.completion {
            shows("binary", "static", "shared", "phony")
            hides("add_files", "target_end", "print")
        }
    }

    fun testEmptyArgumentAlsoOffersLuaExpressions() {
        code { targetBlock(body = "set_kind(<caret>)") }.completion {
            shows("binary", "static", "set_kind", "true")
        }
    }

    fun testPrefixInsideAStringFiltersLanguages() {
        code { targetBlock(body = """set_languages("cxx1<caret>")""") }.completion {
            shows("cxx11", "cxx14", "cxx17")
            hides("c99", "cxx98", "gnuxx17")
        }
    }

    fun testTypingFiltersTheOpenPopup() {
        code { targetBlock(body = """set_languages("<caret>")""") }.completion {
            shows("c99", "cxx98", "cxx11")
            myFixture.type("cxx1")
            val remaining = myFixture.lookupElementStrings.orEmpty()
            assertTrue("Expected cxx11 in $remaining", "cxx11" in remaining)
            assertFalse("Unexpected languages in $remaining", "c99" in remaining || "cxx98" in remaining)
        }
    }

    fun testSingleQuotesAndLongBracketsDelimitStringArguments() {
        for (argument in listOf("'<caret>'", "[[<caret>]]", "[=[<caret>]=]")) {
            code { targetBlock(body = "set_kind($argument)") }.completion {
                shows("binary", "static")
                hides("add_files", "print")
            }
        }
    }

    fun testLongBracketIgnoresItsLeadingNewline() {
        code {
            """
            target("demo")
                set_kind([[
            <caret>
            ]])
            target_end()
            """
        }.completion {
            shows("binary", "static")
        }
    }

    fun testEveryValueTheDocumentationListsIsOffered() {
        val stream = requireNotNull(javaClass.getResourceAsStream("/scripts/xmake-api-docs-signatures.json"))
        val snapshot = stream.bufferedReader().use { Json.parseToJsonElement(it.readText()) }
        val signatures = snapshot.jsonObject.getValue("signatures").jsonObject

        // ArgumentRolesTest checks which properties the snapshot covers against the runtime dump.
        for ((api, entry) in signatures) {
            val enums = entry.jsonObject["enums"]?.jsonObject ?: continue
            val expected = enums.values.flatMap { values -> values.jsonArray.map { it.jsonPrimitive.content } }
            code { targetBlock(body = """$api("<caret>")""") }.completion {
                assertEquals(api, expected.toSet(), items.toSet())
            }
        }
    }

    fun testWarningsAlsoCompleteAfterTheFirstLevel() {
        code { targetBlock(body = """set_warnings("all", "<caret>")""") }.completion {
            shows("all", "none", "error")
            hides("add_files", "set_kind", "print")
        }
    }

    fun testLaterArgumentsOfAddLanguagesUseTheDocumentedSetLanguagesValues() {
        code { targetBlock(body = """add_languages("c99", "c1<caret>")""") }.completion {
            shows("c11", "c17")
            hides("c99")
        }
    }

    fun testMissingCatalogWithholdsDocumentedValues() {
        clearApiCatalog()
        code { targetBlock(body = """set_kind("<caret>")""") }.completion {
            empty()
        }
    }

    fun testOlderInstallationOffersCheckedKindsButNoDocumentedRuntimes() {
        publishRuntimeApiTypes(
            xmakeVersion = "3.0.9",
            valueChecks = listOf(XMakeApiValueCheck("target", "kind", values = listOf("binary", "static"))),
        )
        code { targetBlock(body = """set_kind("<caret>")""") }.completion {
            shows("binary", "static")
            hides("phony", "shared")
        }
        code { targetBlock(body = """set_runtimes("<caret>")""") }.completion {
            empty()
        }
    }

    fun testCheckedLanguageWithPunctuationReplacesTheWholePrefix() {
        publishRuntimeApiTypes(
            valueChecks = listOf(
                XMakeApiValueCheck("target", "languages", values = listOf("c99", "c++17", "gnu99", "cxx26")),
            ),
        )
        code { targetBlock(body = """set_languages("c++1<caret>")""") }.completionInsertion {
            documentContains("""set_languages("c++17")""")
            caretAfterFirst("c++17")
        }
    }

    fun testRuntimeCheckerCanAddValuesForAPropertyWithoutDocumentedChoices() {
        publishRuntimeApiTypes(
            "target.set_license" to "values",
            valueChecks = listOf(
                XMakeApiValueCheck("target", "license", values = listOf("MIT", "Apache-2.0", "AGPL-3.0")),
            ),
        )
        code { targetBlock(body = """set_license("A<caret>")""") }.completion {
            shows("Apache-2.0", "AGPL-3.0")
            hides("MIT")
        }
    }
}
