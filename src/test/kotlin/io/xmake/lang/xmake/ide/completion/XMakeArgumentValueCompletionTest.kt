package io.xmake.lang.xmake.ide.completion

import com.intellij.openapi.vfs.LocalFileSystem
import io.xmake.lang.XMakeTestCase
import io.xmake.project.language.XMakeApiDumpExporter
import io.xmake.project.language.XMakeApiValueCheck
import io.xmake.project.language.XMakeCatalogDecodeResult
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Value completion inside a string argument of an API call: the typed text
 *  decides what is offered, and choosing a value leaves the document the user
 *  meant to type. */
class XMakeArgumentValueCompletionTest : XMakeTestCase() {

    // ---- what is offered ----

    fun testEmptyArgumentListsEveryDocumentedValue() {
        code {
            """
            target("demo")
                set_kind("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("binary", "static", "shared", "phony")
            hides("add_files", "target_end", "print")
        }
    }

    fun testAValueTheProjectAlreadyPassesToTheSameArgumentComesFirst() {
        val scenario = code {
            file("sub/xmake.lua", "target(\"app\") set_kind(\"static\") target_end()")
            """
            includes("sub")
            target("demo")
                set_kind(<caret>)
            target_end()
            """.trimIndent()
        }
        scenario.completion {
            startsWith("static")
            shows("binary", "shared")
        }
    }

    fun testAValueTheProjectPassesInTheInstanceFormComesFirst() {
        code {
            """
            target("app")
                target:set("kind", "shared")
            target_end()
            target("demo")
                set_kind(<caret>)
            target_end()
            """.trimIndent()
        }.completion {
            startsWith("shared")
        }
    }

    fun testEveryValueTheProjectPassesToARestParameterComesFirst() {
        val scenario = code {
            file("sub/xmake.lua", "target(\"app\") set_languages(\"cxx17\", \"c99\") target_end()")
            """
            includes("sub")
            target("demo")
                set_languages(<caret>)
            target_end()
            """.trimIndent()
        }
        scenario.completion {
            assertEquals("Previously used languages should come first", listOf("c99", "cxx17"), items.take(2).sorted())
        }
    }

    fun testAValueTheProjectPassesToAnotherArgumentDoesNotComeFirst() {
        code {
            """
            set_languages("c++")
            target("demo")
                set_kind(<caret>)
            target_end()
            """.trimIndent()
        }.completion {
            startsWith("binary")
        }
    }

    fun testTypedTextNarrowsTheValues() {
        code {
            """
            target("demo")
                set_languages("cxx1<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("cxx11", "cxx14", "cxx17")
            hides("c99", "cxx98", "add_files")
        }
    }

    fun testWarningValuesComeFromTheDocumentedValues() {
        code {
            """
            target("demo")
                set_warnings("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("all", "none", "error")
            hides("add_files", "set_kind", "print")
        }
    }

    // ---- the values are the ones xmake's own checker accepts ----

    fun testValuesComeFromXmakesOwnChecker() {
        publishRuntimeApiTypes(
            valueChecks = listOf(
                XMakeApiValueCheck("target", "languages", values = listOf("c99", "c++17", "gnu99", "cxx26")),
            ),
        )
        code {
            """
            target("demo")
                set_languages("c++1<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""set_languages("c++17")""")
        }
    }

    fun testCheckedValuesReplaceTheDocumentedOnes() {
        publishRuntimeApiTypes(
            valueChecks = listOf(
                XMakeApiValueCheck("target", "encodings", values = listOf("utf-8", "source:gb2312")),
            ),
        )
        code {
            """
            target("demo")
                set_encodings("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("utf-8", "source:gb2312")
            hides("gb2312")
        }
    }

    fun testEachScopeTakesTheValuesOfItsOwnChecker() {
        publishRuntimeApiTypes(
            "package.set_kind" to "values",
            valueChecks = listOf(
                XMakeApiValueCheck("target", "kind", values = listOf("binary", "static")),
                XMakeApiValueCheck("package", "kind", values = listOf("library", "addon")),
            ),
        )
        code {
            """
            package("demo")
                set_kind("<caret>")
            package_end()
            """.trimIndent()
        }.completion {
            shows("library", "addon")
            hides("binary", "static")
        }
    }

    fun testRootScopeUsesTheTargetScopeChecker() {
        publishRuntimeApiTypes(
            valueChecks = listOf(
                XMakeApiValueCheck("target", "kind", values = listOf("binary")),
                XMakeApiValueCheck("package", "kind", values = listOf("library")),
            ),
        )
        code {
            """set_kind("<caret>")"""
        }.completion {
            shows("binary")
            hides("library")
        }
    }

    fun testValuesAcceptedOnlyOnWindowsWithClAreOfferedToo() {
        publishRuntimeApiTypes(
            valueChecks = listOf(
                XMakeApiValueCheck("target", "symbols", values = listOf("debug", "hidden"), windowsClValues = listOf("edit")),
            ),
        )
        code {
            """
            target("demo")
                set_symbols("e<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""set_symbols("edit")""")
        }
    }

    fun testWhereXmakeShipsNoCheckerTheDocumentedValuesStandIn() {
        publishRuntimeApiTypes(
            valueChecks = listOf(XMakeApiValueCheck("target", "kind", values = listOf("binary"))),
        )
        code {
            """
            target("demo")
                set_runtimes("MT<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("MT", "MTd")
        }
    }

    fun testAPropertyOnlyXmakesCheckerKnowsCompletes() {
        // xmake checks the vector extensions; the docs list no values for them.
        publishRuntimeApiTypes(
            valueChecks = listOf(XMakeApiValueCheck("target", "vectorexts", values = listOf("avx", "avx2", "neon"))),
        )
        code {
            """
            target("demo")
                add_vectorexts("a<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("avx", "avx2")
            hides("neon")
        }
    }

    fun testSingleQuotesAndBothLongBracketFormsAreStringArguments() {
        for (argument in listOf("'<caret>'", "[[<caret>]]", "[=[<caret>]=]")) {
            code {
                """
                target("demo")
                    set_kind($argument)
                target_end()
                """.trimIndent()
            }.completion {
                shows("binary", "static")
                hides("add_files", "print")
            }
        }
    }

    fun testLongBracketSkipsItsLeadingNewline() {
        code {
            """
            target("demo")
                set_kind([[
            <caret>
            ]])
            target_end()
            """.trimIndent()
        }.completion {
            shows("binary", "static")
        }
    }

    fun testStringOutsideAnApiCallStaysQuiet() {
        code {
            """
            local kind = "st<caret>"
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testStringArgumentOfUnregisteredApiStaysQuiet() {
        code {
            """
            target("demo")
                set_basename("st<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testValueApiInForeignScopeStaysQuietLikeXmake() {
        code {
            """
            option("demo")
                set_kind("st<caret>")
            option_end()
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testShadowedValueApiStaysQuiet() {
        code {
            """
            local function set_kind(kind)
            end
            set_kind("st<caret>")
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testGlobalReplacementInAnIncludedFileHidesBuiltinArgumentValues() {
        code {
            file("override.lua", "function set_kind(left, right) end")
            """
            includes("override.lua")
            set_kind("<caret>")
            """
        }.completion { hides("binary", "static", "shared") }
    }

    fun testRepeatedPolicyCallOffersNamesOnlyWhileTheBindingStaysBuiltin() {
        val helper = """function configure() set_policy("c<caret>", true) end"""
        code { "$helper\nconfigure()\nconfigure()" }.completion {
            shows("check.auto_ignore_flags", "compatibility.version")
        }
        code { "$helper\nconfigure()\nfunction set_policy(name, value) end\nconfigure()" }.completion {
            hides("check.auto_ignore_flags", "compatibility.version")
        }
    }

    fun testLuaCallsDoNotPromoteTheirStringsInBuiltinCompletion() {
        code {
            file("custom.lua", "function set_kind(value) end")
            """
            set_kind(<caret>)
            on_load(function (target)
                import("custom", {inherit = true})
                set_kind("phony")
            end)
            function configure() set_kind("static") end
            configure()
            function set_kind(kind) end
            configure()
            set_kind("shared")
            """
        }.completion {
            startsWith("binary")
            shows("static", "shared", "phony")
        }
    }

    fun testMemberValueApiStaysQuiet() {
        code {
            """
            local helper = {}
            helper.set_kind("st<caret>")
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    // ---- the instance form: xmake implements set_kind(v) as target:set("kind", v) ----

    fun testInstancePropertyPopupListsMultipleMatches() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:set("<caret>")
                end)
            target_end()
            """.trimIndent()
        }.completion {
            shows("kind", "basename")
            hides("add_files", "target_end")
        }
    }

    fun testInstanceValueArgumentCompletesThePropertyValues() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:set("kind", "st<caret>")
                end)
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    on_load(function (target)
                        target:set("kind", "static")
                    end)
                target_end()
                """.trimIndent()
            )
        }
    }

    fun testInstancePropertyInsertionLeavesTheCallWellFormed() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:set("ba<caret>")
                end)
            target_end()
            """.trimIndent()
        }.completionInsertion(select = "basename") {
            documentIs(
                """
                target("demo")
                    on_load(function (target)
                        target:set("basename")
                    end)
                target_end()
                """.trimIndent()
            )
        }
    }

    fun testUnknownInstanceReceiverStaysQuiet() {
        code {
            """
            local thing = {}
            thing:set("ki<caret>")
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testInstancePropertyEndsItsLineUnclosedInsideTheCallback() {
        // Found in the real IDE: until the argument is closed, the parser hangs
        // the call on the call that opens the callback, not on `target:set(`.
        code {
            """
            target("demo")
                on_load(function (target)
                    target:set("ki<caret>
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    on_load(function (target)
                        target:set("kind
                target_end()
                """.trimIndent()
            )
        }
    }

    fun testInstancePropertyEndsItsLineUnclosedBeforeTheClosingEnd() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:set("ki<caret>
                end)
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    on_load(function (target)
                        target:set("kind
                    end)
                target_end()
                """.trimIndent()
            )
        }
    }

    fun testInstanceValueEndsItsLineUnclosedInsideTheCallback() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:set("kind", "st<caret>
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    on_load(function (target)
                        target:set("kind", "static
                target_end()
                """.trimIndent()
            )
        }
    }

    // ---- what a chosen value leaves in the document ----

    fun testBareArgumentCompletesAQuotedValue() {
        code {
            """
            target("demo")
                set_kind(bin<caret>)
            target_end()
            """.trimIndent()
        }.completionInsertion(select = "binary") {
            documentContains("""set_kind("binary")""")
        }
    }

    fun testBareArgumentRanksTheValueFirst() {
        code {
            """
            target("demo")
                set_kind(bin<caret>)
            target_end()
            """.trimIndent()
        }.completion {
            // `before_install` matches `bin` inside its words; the value still leads.
            startsWith("binary")
        }
    }

    fun testAValueTypedInFullIsOnlyCompletedToAString() {
        code {
            """
            target("demo")
                set_kind(phony<caret>)
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""set_kind("phony")""")
        }
    }

    fun testEmptyArgumentListsTheValues() {
        code {
            """
            target("demo")
                set_kind(<caret>)
            target_end()
            """.trimIndent()
        }.completion {
            shows("binary", "static")
        }
    }

    fun testBareArgumentKeepsTheNamesOfTheScope() {
        code {
            """
            target("demo")
            local dep_list = {"demo"}
            target("app")
                add_deps(de<caret>)
            target_end()
            """.trimIndent()
        }.completion {
            shows("dep_list", "demo")
        }
    }

    fun testBareArgumentOfAnInstanceCallCompletesAQuotedValue() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:set("kind", st<caret>)
                end)
            target_end()
            """.trimIndent()
        }.completionInsertion(select = "static") {
            documentContains("""target:set("kind", "static")""")
        }
    }

    fun testTheCalleeOfANestedCallIsNotAnArgument() {
        code {
            """
            target("demo")
                set_kind(get_kind(<caret>))
            target_end()
            """.trimIndent()
        }.completion {
            hides("binary", "static")
        }
    }

    fun testUniqueMatchIsInsertedWithoutAPopup() {
        code {
            """
            target("demo")
                set_kind("st<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    set_kind("static")
                target_end()
                """.trimIndent()
            )
            caretAfterFirst("static")
        }
    }

    fun testChosenValueReplacesTheTypedTextWithTheDocumentedCase() {
        code {
            """
            target("demo")
                set_kind("ST<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    set_kind("static")
                target_end()
                """.trimIndent()
            )
        }
    }

    fun testChosenNameReplacesTheTextAroundAMidStringCaret() {
        code {
            """
            target("app")
            target_end()
            target("demo")
                add_deps("ap<caret>px")
            target_end()
            """.trimIndent()
        }.completionInsertion(select = "app") {
            documentContains("""add_deps("app")""")
        }
    }

    fun testChosenModuleSegmentReplacesTheTextAroundAMidStringCaret() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.ba<caret>se_old")
                end)
            target_end()
            """.trimIndent()
        }.completionInsertion(select = "base") {
            documentContains("""import("core.base")""")
            caretAfterFirst("core.base")
        }
    }

    fun testChosenValueReplacesTheTextAroundAMidStringCaret() {
        code {
            """
            target("demo")
                set_kind("stat<caret>ic_old")
            target_end()
            """.trimIndent()
        }.completionInsertion(select = "static") {
            documentIs(
                """
                target("demo")
                    set_kind("static")
                target_end()
                """.trimIndent()
            )
            caretAfterFirst("static")
        }
    }

    fun testChosenValueReplacesTheRemainderOfADottedValue() {
        code {
            """set_policy("build.c<caret>.cache")"""
        }.completionInsertion(select = "build.ccache") {
            documentIs("""set_policy("build.ccache")""")
            caretAfterFirst("build.ccache")
        }
    }

    fun testChosenValueReplacesTypedTextInsideLongBrackets() {
        code {
            """
            target("demo")
                set_kind([[st<caret>]])
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    set_kind([[static]])
                target_end()
                """.trimIndent()
            )
        }
    }

    fun testChosenValueReplacesTypedTextInUnterminatedString() {
        code {
            """
            target("demo")
                set_kind("st<caret>
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    set_kind("static
                """.trimIndent()
            )
        }
    }

    fun testCaretOnTheLineBreakAfterAnUnterminatedStringIsStillInTheArgument() {
        code {
            """
            target("demo")
                set_kind("st<caret>
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    set_kind("static
                target_end()
                """.trimIndent()
            )
        }
    }

    // ---- path arguments: every API xmake registers as `paths` ----

    fun testPathTypedApiListsTheDirectoryTypedSoFar() {
        publishRuntimeApiTypes("target.add_files" to "paths")
        code {
            file("src/main.c", "int main() {}")
            file("src/util/helper.c", "")
            file("doc/readme.txt", "")
            """
            target("demo")
                add_files("src/<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("src/main.c", "src/util/")
            hides("doc/readme.txt", "add_files", "target_end")
        }
    }

    fun testPathTypedApiInsertsTheSingleMatchingEntry() {
        publishRuntimeApiTypes("target.add_files" to "paths", "target.set_targetdir" to "paths")
        code {
            file("src/main.c", "int main() {}")
            file("doc/readme.txt", "")
            """
            target("demo")
                add_files("sr<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    add_files("src/")
                target_end()
                """.trimIndent()
            )
        }
        // The files of the first block stay in the fixture's file system.
        code {
            """
            target("demo")
                set_targetdir("do<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentIs(
                """
                target("demo")
                    set_targetdir("doc/")
                target_end()
                """.trimIndent()
            )
        }
    }

    fun testInstancePathPropertyListsDirectories() {
        publishRuntimeApiTypes("target.add_includedirs" to "paths")
        code {
            file("src/main.c", "int main() {}")
            file("doc/readme.txt", "")
            """
            target("demo")
                on_load(function (target)
                    target:add("includedirs", "<caret>")
                end)
            target_end()
            """.trimIndent()
        }.completion {
            shows("src/", "doc/")
        }
    }

    fun testValueTypedApiDoesNotCompletePaths() {
        publishRuntimeApiTypes("target.set_basename" to "values")
        code {
            file("src/main.c", "int main() {}")
            """
            target("demo")
                set_basename("sr<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testPathTypedApiOfAnotherScopeStaysQuiet() {
        publishRuntimeApiTypes("target.add_files" to "paths")
        code {
            file("src/main.c", "int main() {}")
            """
            option("demo")
                add_files("sr<caret>")
            option_end()
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testProjectDirMacroResolvesAgainstTheProjectRoot() {
        publishRuntimeApiTypes("target.add_files" to "paths")
        code {
            file("sub/xmake.lua", "target(\"lib\")")
            file("src/main.c", "int main() {}")
            """
            includes("sub")
            add_files("$(projectdir)/sr<caret>")
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_files("$(projectdir)/src/")""")
        }
    }

    fun testScriptDirMacroResolvesNextToTheScript() {
        publishRuntimeApiTypes("target.add_files" to "paths")
        code {
            file("sub/src/lib.c", "")
            script("sub/xmake.lua", """add_files("$(scriptdir)/sr<caret>")""")
        }.completionInsertion {
            documentContains("""add_files("$(scriptdir)/src/")""")
        }
    }

    fun testUnknownMacroStaysQuiet() {
        publishRuntimeApiTypes("target.add_files" to "paths")
        code {
            file("src/main.c", "int main() {}")
            """
            add_files("$(builddir)/sr<caret>")
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testPathArgumentEndsItsLineUnclosedLikeTheRealIdeTypedIt() {
        // Found in the real IDE: a completed call, then a second one whose
        // string the user has not closed yet, caret on the line break.
        publishRuntimeApiTypes("target.add_files" to "paths")
        code {
            file("src/main.c", "int main() {}")
            file("doc/readme.txt", "")
            """
            target("demo")
                add_files("src/main.c") add_files("$(projectdir)/<caret>
            target_end()
            """.trimIndent()
        }.completion {
            shows("$(projectdir)/src/", "$(projectdir)/doc/")
            hides("$(projectdir)/src/main.c", "add_files", "target_end")
        }
    }

    fun testAbsolutePathListsTheDirectoryTypedSoFar() {
        publishRuntimeApiTypes("target.add_files" to "paths")
        // A real directory on disk: the fixture keeps its own files in an
        // in-memory file system whose paths are not absolute host paths.
        val base = File(temporaryDirectory("xmake-abs"), "assets").apply { mkdir() }
        File(base, "src").mkdir()
        File(base, "readme.txt").writeText("")
        val directory = base.path.replace('\\', '/')
        LocalFileSystem.getInstance().refreshAndFindFileByPath(directory)?.refresh(false, true)
        code {
            """
            add_files("$directory/s<caret>")
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_files("$directory/src/")""")
        }
    }

    // ---- vocabularies xmake owns: platforms, archs, modes, toolchains, tools ----

    fun testPlatformArgumentListsThePlatformsXmakeShips() {
        publishRuntimeApiTypes(
            "target.set_plat" to "values",
            platforms = listOf("windows", "linux", "mingw"),
        )
        code {
            """
            target("demo")
                set_plat("win<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""set_plat("windows")""")
        }
    }

    fun testArchArgumentNarrowsToTheTypedPrefix() {
        publishRuntimeApiTypes("target.set_arch" to "values", archs = listOf("x86_64", "x86", "arm64"))
        code {
            """
            target("demo")
                set_arch("x86<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("x86_64", "x86")
            hides("arm64")
        }
    }

    fun testModeArgumentListsTheBuiltinModes() {
        publishRuntimeApiTypes(
            "set_defaultmode" to "values",
            modes = listOf("debug", "release"),
        )
        code {
            """set_defaultmode("de<caret>")"""
        }.completionInsertion {
            documentIs("""set_defaultmode("debug")""")
        }
    }

    fun testToolchainArgumentListsTheToolchainsXmakeShips() {
        publishRuntimeApiTypes("target.set_toolchains" to "values", toolchains = listOf("clang", "clang-cl", "gcc"))
        code {
            """
            target("demo")
                set_toolchains("cla<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("clang", "clang-cl")
            hides("gcc")
        }
    }

    fun testToolsetToolArgumentListsTheToolsXmakeShips() {
        publishRuntimeApiTypes("target.set_toolset" to "keyvalues", tools = listOf("gcc", "gxx", "cl"))
        code {
            """
            target("demo")
                set_toolset("cc", "gc<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""set_toolset("cc", "gcc")""")
        }
    }

    fun testIsPlatTakesThePlatformVocabulary() {
        publishRuntimeApiTypes(platforms = listOf("windows", "linux"))
        code {
            """is_plat("lin<caret>")"""
        }.completionInsertion {
            documentIs("""is_plat("linux")""")
        }
    }

    // ---- names the project declares ----

    fun testDependencyArgumentListsTargetsDeclaredInAnIncludedFile() {
        code {
            file("sub/xmake.lua", "target(\"libfoo\") set_kind(\"static\") target_end()")
            """
            includes("sub")
            target("app")
                add_deps("lib<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_deps("libfoo")""")
        }
    }

    fun testDependencyArgumentListsTargetsOfAnIncludedPlainLuaFile() {
        code {
            file("targets.lua", "target(\"fromlua\") set_kind(\"binary\") target_end()")
            """
            includes("targets.lua")
            target("app")
                add_deps("from<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_deps("fromlua")""")
        }
    }

    fun testRuleArgumentListsDeclaredAndBuiltinRules() {
        publishRuntimeApiTypes(builtinRules = listOf("c++.build", "mode.debug"))
        code {
            """
            rule("myrule")
                set_extensions(".c")
            rule_end()
            target("demo")
                add_rules("m<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("mode.debug", "myrule")
            hides("c++.build")
        }
    }

    fun testOptionArgumentListsDeclaredOptions() {
        code {
            """
            option("opt_a")
            option_end()
            option("opt_b")
            option_end()
            target("demo")
                add_options("opt<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("opt_a", "opt_b")
        }
    }

    fun testDependencyArgumentOffersTargetsDeclaredInTheCurrentFile() {
        code {
            """
            target("app")
                add_deps("ap<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_deps("app")""")
        }
    }

    fun testADependencyInsideAnOptionNamesAnOption() {
        code {
            """
            target("app")
            target_end()
            option("fast")
            option_end()
            option("demo")
                add_deps("f<caret>")
            option_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_deps("fast")""")
        }
    }

    // ---- a value of the type the docs give the argument ----

    fun testABooleanArgumentOffersTrueAndFalseFirst() {
        code {
            """
            option("fast")
                set_showmenu(<caret>)
            option_end()
            """.trimIndent()
        }.completion {
            shows("true", "false")
            assertEquals(setOf("true", "false"), items.take(2).toSet())
        }
    }

    fun testABooleanArgumentTakesTheValueAsItIsWritten() {
        code {
            """
            option("fast")
                set_showmenu(fa<caret>)
            option_end()
            """.trimIndent()
        }.completionInsertion(select = "false") {
            documentContains("""set_showmenu(false)""")
        }
    }

    // ---- what xmake names for the argument ----

    fun testAPropertyXmakesCheckerKnowsCompletesWithoutATableEntry() {
        publishRuntimeApiTypes(
            "target.set_license" to "values",
            valueChecks = listOf(
                XMakeApiValueCheck("target", "license", values = listOf("MIT", "Apache-2.0", "AGPL-3.0")),
            ),
        )
        code {
            """
            target("demo")
                set_license("A<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("Apache-2.0", "AGPL-3.0")
            hides("MIT", "add_files")
        }
    }

    fun testEveryPropertyXmakeChecksTheValuesOfCompletesThem() {
        // Saved from xmake 3.1.2: the types its interpreter registered and the values its own checkers accept.
        val registrations = realApiTypes()
        publishRuntimeApiTypes(*registrations, valueChecks = realValueChecks())

        realValueChecks().forEach { check ->
            completesTheValuesOf(check.scope, writingApiOf(registrations, check.scope, check.api), check.values + check.windowsClValues)
        }
    }

    fun testEveryValueTheDocumentationListsIsOffered() {
        assertEquals(
            listOf(
                "set_encodings", "set_exceptions", "set_fpmodels", "set_kind", "set_languages", "set_optimize",
                "set_runtimes", "set_strip", "set_symbols", "set_toolset", "set_warnings",
            ),
            documentedValuesOfTheDocs().keys.toList(),
        )
        documentedValuesOfTheDocs().forEach { (api, values) -> completesTheValuesOf("target", api, values) }
    }

    fun testAnApiSharesTheValuesTheDocsListForItsProperty() {
        // xmake-docs lists the language values on `set_languages` only.
        code {
            """
            target("demo")
                add_languages("c<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("c99", "c11")
        }
    }

    fun testAnArrayParameterCompletesTheValuesOfEveryArgument() {
        code {
            """
            target("demo")
                add_languages("c99", "c1<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("c11", "c17")
        }
    }

    fun testDocumentedEnumsAreWithheldWhenInstalledXMakeIsOlderOrUnknown() {
        for (version in listOf("3.0.9+HEAD.2b184e178", "3.1.1", null, "", "unknown")) {
            publishRuntimeApiTypes(xmakeVersion = version)
            code {
                """
                target("demo")
                    set_kind("<caret>")
                target_end()
                """.trimIndent()
            }.completion {
                empty()
            }
            code {
                """
                target("demo")
                    set_runtimes("<caret>")
                target_end()
                """.trimIndent()
            }.completion {
                empty()
            }
        }
        clearApiCatalog()
        code {
            """
            target("demo")
                set_kind("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testDocumentedParameterTypesRemainAvailableBelowBaseline() {
        publishRuntimeApiTypes(xmakeVersion = "3.0.9")
        code {
            """
            target("demo")
                on_load(<caret>)
            target_end()
            """.trimIndent()
        }.completion {
            startsWith("function")
        }
    }

    fun testDocumentedEnumsAreOfferedWhenInstalledXMakeMeetsBaseline() {
        for (version in listOf("3.1.2", "3.1.2+HEAD.000000000", "3.2.0")) {
            publishRuntimeApiTypes(xmakeVersion = version)
            code {
                """
                target("demo")
                    set_kind("<caret>")
                target_end()
                """.trimIndent()
            }.completion {
                shows("binary", "static")
            }
        }
    }

    fun testRuntimeChecksAndRuntimesTakePrecedenceOverDocumentedEnums() {
        publishRuntimeApiTypes(
            xmakeVersion = "3.1.2",
            valueChecks = listOf(XMakeApiValueCheck("target", "kind", values = listOf("binary", "static"))),
            runtimes = listOf("MT", "MD"),
        )
        code {
            """
            target("demo")
                set_kind("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("binary", "static")
            hides("phony", "shared")
        }
        code {
            """
            target("demo")
                set_runtimes("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("MT", "MD")
            hides("gnustl_static", "stlport_static")
        }

        publishRuntimeApiTypes(
            xmakeVersion = "3.0.9",
            valueChecks = listOf(XMakeApiValueCheck("target", "kind", values = listOf("binary", "static"))),
            runtimes = listOf("MT", "MD"),
        )
        code {
            """
            target("demo")
                set_kind("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("binary", "static")
            hides("phony")
        }
        code {
            """
            target("demo")
                set_runtimes("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("MT", "MD")
            hides("gnustl_static")
        }
    }

    private fun completesTheValuesOf(scope: String, api: String, values: List<String>) {
        code {
            """
            $scope("demo")
                $api("<caret>")
            ${scope}_end()
            """.trimIndent()
        }.completion {
            assertTrue("Missing fixture values for $scope.$api", values.isNotEmpty())
            shows(*values.toTypedArray())
        }
    }

    private fun realValueChecks(): List<XMakeApiValueCheck> =
        (XMakeApiDumpExporter.decodeXMakeApiDumpPayload(File(testDataPath, "xmake_api_value_checks_v3_1_2.json").readText())
            as XMakeCatalogDecodeResult.Success).value.apiValueChecks

    /** `"scope.api"` to the xmake type of the v3.1.2 registry. */
    private fun realApiTypes(): Array<Pair<String, String>> =
        (Json.Default.parseToJsonElement(File(testDataPath, "xmake_api_types_v3_1_2.json").readText()) as JsonObject)
            .getValue("registrations").jsonObject
            .map { (name, type) -> name to (type as JsonPrimitive).content }
            .toTypedArray()

    /** An API xmake registers to write [property] in [scope]: `set_vectorexts` is not one, `add_vectorexts` is. */
    private fun writingApiOf(registrations: Array<Pair<String, String>>, scope: String, property: String): String =
        registrations.first { it.first == "$scope.set_$property" || it.first == "$scope.add_$property" }
            .first.substringAfterLast('.')

    /** Every API the docs snapshot lists values for, with those values. */
    private fun documentedValuesOfTheDocs(): Map<String, List<String>> =
        (Json.Default.parseToJsonElement(
            requireNotNull(javaClass.getResourceAsStream("/scripts/xmake-api-docs-signatures.json")).readBytes().decodeToString(),
        ) as JsonObject).getValue("signatures").jsonObject.mapNotNull { (api, entry) ->
            entry.jsonObject["enums"]?.jsonObject
                ?.flatMap { (_, values) -> values.jsonArray.map { it.jsonPrimitive.content } }
                ?.takeIf { it.isNotEmpty() }
                ?.let { api to it }
        }.toMap()

    // ---- a callback of the type the docs give the argument ----

    fun testACallbackArgumentPutsTheFunctionKeywordFirst() {
        code {
            """
            target("demo")
                on_load(<caret>)
            target_end()
            """.trimIndent()
        }.completion {
            startsWith("function")
            shows("true", "set_kind")
        }
    }

    fun testACallbackOptionPutsTheFunctionKeywordFirst() {
        code {
            """
            package("demo")
                add_urls("https://example.com/$(version).tar.gz", {version = <caret>})
            package_end()
            """.trimIndent()
        }.completion {
            startsWith("function")
        }
    }

    fun testAStringIsNotCompletedWhereACallbackIsExpected() {
        code {
            """
            target("demo")
                on_load("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            empty()
        }
    }

    fun testCodeInsideACallbackIsNotCompletedAsTheCallbackArgument() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.en<caret>
                end)
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("json.encode")
        }
    }

    fun testAHelperCalledFromAnOptionNamesOptions() {
        code {
            """
            target("app")
            target_end()
            option("fast")
            option_end()
            function common()
                add_deps("f<caret>")
            end
            option("demo")
                common()
            option_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_deps("fast")""")
        }
    }

    fun testACallShadowedByALocalDoesNotDeclareAName() {
        code {
            file("shadow.lua", "local target = function () end target(\"applesauce\")")
            """
            includes("shadow.lua")
            target("apple")
            target_end()
            target("demo")
                add_deps("appl<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_deps("apple")""")
        }
    }

    fun testDeclaredNamesReadABareStringArgumentInTheCurrentFile() {
        code {
            """
            target "sugar"
            target("app")
                add_deps("su<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_deps("sugar")""")
        }
    }

    fun testDeclaredNamesReadABareStringArgumentInAnIncludedFile() {
        code {
            file("sub/xmake.lua", """target "lib"""")
            """
            includes("sub")
            target("app")
                add_deps("li<caret>")
            target_end()
            """.trimIndent()
        }.completionInsertion {
            documentContains("""add_deps("lib")""")
        }
    }

    // ---- instance form: get / del / remove name a property first ----

    fun testInstanceGetCompletesEveryProperty() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:get("file<caret>")
                end)
            target_end()
            """.trimIndent()
        }.completion {
            shows("files")
            hides("kind", "add_files")
        }
    }

    fun testInstanceRemoveCompletesTheListProperties() {
        code {
            """
            target("demo")
                on_load(function (target)
                    target:remove("in<caret>")
                end)
            target_end()
            """.trimIndent()
        }.completion {
            shows("includedirs", "installfiles")
            hides("kind")
        }
    }

    // ---- the popup follows continued typing ----

    fun testTypingNarrowsThePopup() {
        code {
            """
            target("demo")
                set_languages("<caret>")
            target_end()
            """.trimIndent()
        }.completion {
            shows("c99", "cxx98", "cxx11")
            myFixture.type("cxx1")
            val items = myFixture.lookupElementStrings.orEmpty()
            assertTrue(items.contains("cxx11"))
            assertFalse(items.contains("c99"))
            assertFalse(items.contains("cxx98"))
        }
    }
}
