package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis

class ImportReceiverCompletionTest : XMakeTestCase() {

    fun testScriptCompletionOffersBothTheAliasAndTheAnonymousCapture() {
        code {
            targetHook(
                body = """
                    local localCodec = import("core.base.json", {alias = "codec"})
                    local localVersion = import("core.base.semver", {anonymous = true})
                    <caret>
                """
            )
        }.completion {
            shows("codec", "localCodec", "localVersion")
            hides("json", "semver")
        }
    }

    fun testCompletionIncludesReceiverAndCaptureNamesOnceAndSkipsAnonymousBasenames() {
        code {
            targetHook(
                body = """
                    local first = import("core.base.json", {alias = "codec"})
                    local second = import("core.base.json", {alias = "codec"})
                    local options = import("core.base.option", {anonymous = true})
                    probe()
                """
            )
        }.editor {
            val imports = project.xmakeAnalysis.imports
            val place = identifiers("probe").single()
            val names = imports.importedReceiverNames(xmakeFile, place)
            assertEquals(listOf("codec", "first", "options", "second"), names.sorted())
            assertTrue(imports.isImportedReceiver(xmakeFile, "codec", place))
            assertFalse(imports.isImportedReceiver(xmakeFile, "first", place))
            assertFalse(imports.isImportedReceiver(xmakeFile, "second", place))
            assertFalse(imports.isImportedReceiver(xmakeFile, "options", place))
        }
    }
}
