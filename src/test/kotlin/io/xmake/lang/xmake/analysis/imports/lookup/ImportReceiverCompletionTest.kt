package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.imports.importsAt
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.ide.completion.candidates.XMakeCompletionCandidate
import io.xmake.lang.xmake.ide.completion.candidates.XMakeIdentifierCompletionSource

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

    fun testCompletionAndLookupChooseTheSameBindingForConflictingNames() {
        code {
            targetHook(body = """
                inherit("core.base.json")
                beforeAliases()
                import("core.base.option", {alias = "encode"})
                import("core.base.semver", {alias = "path"})
                local decode = 42
                probe()
            """)
        }.editor {
            val script = ApiLookupView.SCRIPT_GLOBAL_ROOT
            val before = identifiers("beforeAliases").single()
            for (name in listOf("decode", "encode")) {
                val symbol = VisibleSymbolResolver.find(before, name, context = script) as VisibleSymbol.InheritedApi
                assertEquals("core.base.json.$name", symbol.api.fullName)
            }
            assertTrue(VisibleSymbolResolver.find(before, "path", context = script) is VisibleSymbol.BuiltinModule)

            val place = identifiers("probe").single()
            val candidates = XMakeIdentifierCompletionSource.identifierCompletions(project, script, xmakeFile, place)
            val modules = candidates.filterIsInstance<XMakeCompletionCandidate.Module>()
            val locals = candidates.filterIsInstance<XMakeCompletionCandidate.VisibleDeclaration>()
            val functions = candidates.filterIsInstance<XMakeCompletionCandidate.Api>()

            assertTrue(VisibleSymbolResolver.find(place, "decode", context = script) is VisibleSymbol.LuaBinding)
            assertEquals(1, locals.count { it.declaration.name == "decode" })
            for ((name, path) in listOf("encode" to "core.base.option", "path" to "core.base.semver")) {
                val receiver = VisibleSymbolResolver.find(place, name, context = script) as VisibleSymbol.ImportedModule
                assertEquals(path, receiver.modulePath.value)
                assertEquals("imported module", modules.single { it.name == name }.typeText)
            }
            assertTrue(functions.none { it.entry.name in setOf("decode", "encode", "path") })
            assertEquals("core.base.json.savefile", functions.single { it.entry.name == "savefile" }.entry.api.fullName)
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
                    <caret>
                """
            )
        }.editor {
            val imports = xmakeFile.importsAt(identifiers("probe").single())
            val expected = listOf("codec", "first", "options", "second")
            assertEquals(expected, imports.importedNames.sorted())
            assertNotNull(imports.resolveReceiver("codec"))
            assertNull(imports.resolveReceiver("first"))
            assertNull(imports.resolveReceiver("second"))
            assertNull(imports.resolveReceiver("options"))

            val completion = completeBasic()
            for (name in expected) completion.item(name)
            completion.hides("json", "option")
        }
    }
}
