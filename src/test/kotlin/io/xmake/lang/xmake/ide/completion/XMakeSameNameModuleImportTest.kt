package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.IdeCodeBuilder

/** Both imports spell the module "hello". Each receiver must keep the file chosen by its rootdir. */
class XMakeSameNameModuleImportTest : XMakeTestCase() {
    private val firstAlias = """import("hello", {rootdir = "mods/a", alias = "ha"})"""
    private val aliases = """
        $firstAlias
        import("hello", {rootdir = "mods/b", alias = "hb"})
    """.trimIndent()
    private val captures = """
        local ha = import("hello", {rootdir = "mods/a"})
        local hb = import("hello", {rootdir = "mods/b"})
    """.trimIndent()

    override fun setUp() {
        super.setUp()
        val source = IdeCodeBuilder()
        myFixture.addFileToProject("mods/a/hello.lua", source.luaModule("from_a", "shared"))
        myFixture.addFileToProject("mods/b/hello.lua", source.luaModule("from_b", "shared"))
    }

    fun testSingleAliasUsesItsRootDirectory() {
        code { targetHook(body = "$firstAlias\nha.<caret>") }.completion {
            shows("from_a", "shared")
            hides("from_b")
        }
    }

    fun testAliasesKeepDistinctModules() = checkBothReceivers(aliases)

    fun testCapturedReturnValuesKeepDistinctModules() = checkBothReceivers(captures)

    fun testLocalCopiesOfAliasesKeepDistinctModules() =
        checkBothReceivers("$aliases\nlocal a = ha\nlocal b = hb", "a", "b")

    fun testLocalCopiesOfCapturedValuesKeepDistinctModules() =
        checkBothReceivers("$captures\nlocal a = ha\nlocal b = hb", "a", "b")

    private fun checkBothReceivers(imports: String, first: String = "ha", second: String = "hb") {
        checkReceiver(imports, first, "mods/a/hello.lua", "from_a", "from_b")
        checkReceiver(imports, second, "mods/b/hello.lua", "from_b", "from_a")
    }

    private fun checkReceiver(imports: String, receiver: String, path: String, own: String, other: String) {
        code { targetHook(body = "$imports\n$receiver.<caret>") }.completion {
            shows(own, "shared")
            hides(other)
        }

        code {
            targetHook(body = "$imports\n$receiver.$own()\n$receiver.shared()\n$receiver.$other()")
        }.editor {
            fun reference(name: String) = requireNotNull(file.findReferenceAt(identifiers(name).single().textOffset))

            assertNull("$receiver.$other()", reference(other).resolve())
            val module = projectFile(path)
            for (name in listOf(own, "shared")) {
                val call = "$receiver.$name()"
                val target = requireNotNull(reference(name).resolve()) { "Unresolved $call" }.navigationElement
                assertEquals(call, module.virtualFile, target.containingFile.virtualFile)
                // Plain text may have just one leaf. With Lua PSI this points at the exact name.
                val declaration = requireNotNull(module.findElementAt(module.text.indexOf("$name()")))
                assertEquals(call, declaration.textOffset, target.textOffset)
            }
        }
    }
}
