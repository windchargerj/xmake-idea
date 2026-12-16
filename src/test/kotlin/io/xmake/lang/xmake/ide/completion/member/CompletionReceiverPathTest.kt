package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.completionParameters
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.site.CompletionSite

/** The receiver is split before type inference: its first segment names a binding, later
 *  segments are qualifiers, and the completion path keeps the semantic qualifier after a
 *  module binding. */
class CompletionReceiverPathTest : XMakeTestCase() {

    fun testDirectoryMembersMatchDirectImportThroughAliasAndCopy() {
        checkDirectoryCompletions("""import("core", {alias = "sdk"})""", "sdk", "saved")
    }

    fun testCapturedDirectoryMatchesDirectImport() {
        checkDirectoryCompletions("""local captured = import("core", {alias = "sdk"})""", "sdk", "saved", "captured")
    }

    private fun checkDirectoryCompletions(statement: String, vararg receivers: String) {
        publishInstallationWithCoreModules()
        // Read the directory first so a direct import cannot populate its members.
        val candidates = receivers.associateWith { receiver ->
            code {
                targetHook(body = """
                    $statement
                    local saved = sdk
                    $receiver.base.json.<caret>
                """)
            }.completion().items.toSet()
        }
        val direct = code {
            targetHook(body = """
                import("core.base.json")
                json.<caret>
            """)
        }.completion().shows("encode", "decode").hides("join")
        for ((receiver, members) in candidates) {
            assertEquals(receiver, direct.items.toSet(), members)
        }
    }

    fun testDirectoryImportDoesNotEscapeItsHook() {
        publishInstallationWithCoreModules()
        code {
            targetBlock(body = """
                on_load(function (target)
                    import("core", {alias = "sdk"})
                end)
                on_build(function (target)
                    sdk.base.json.<caret>
                end)
            """)
        }.completion { hides("encode") }
    }

    fun testLocalDirectoryDoesNotBorrowTheInstalledModuleTree() {
        publishInstallationWithCoreModules()
        code {
            file("localmods/core/entry.lua", luaModule("local_only"))
            targetHook(body = """
                import("core", {rootdir = "localmods", alias = "sdk"})
                local saved = sdk
                saved.base.json.<caret>
            """)
        }.completion { hides("encode") }
    }

    fun testABareBuiltinModuleCompletesItsOwnMembers() {
        val result = detectMemberContext("os.<caret>")

        val module = assertInstanceOf(result, CompletionContext.MemberAccess.Module::class.java)
        assertEquals("os", module.receiver.path.value)
        assertEquals(XMakeType.Module(module.receiver.path), module.receiver.value.type)
    }

    /** `core.base` is not a directly visible bare module here. Returning no context is safer
     *  than reducing it to `core`; an imported canonical path is the way dotted module access
     *  is resolved. */
    fun testADottedBuiltinPathIsNotReducedToItsRootModule() {
        assertNull(detectMemberContext("core.base.<caret>"))
    }

    fun testAnUnknownColonReceiverHasNoInstanceFallback() {
        assertNull(detectMemberContext("target:<caret>"))
    }

    private fun detectMemberContext(code: String): CompletionContext.MemberAccess? {
        var result: CompletionContext.MemberAccess? = null
        this.code { code }.editor {
            val parameters = completionParameters()
            result = CompletionMemberAccessAnalyzer.detect(requireNotNull(CompletionSite.from(parameters)))
        }
        return result
    }
}
