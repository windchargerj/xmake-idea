package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.language.XMakeFile

class XMakeDeclaredNamesTest : XMakeTestCase() {

    fun testIncludedTargetInheritsTheNamespaceOfItsIncludingCall() {
        myFixture.addFileToProject("sub/xmake.lua", """target("lib") target_end()""")
        val file = configureXMakeLua(
            """
            namespace("p")
                includes("sub")
                target("app")
                    add_deps("lib")
                target_end()
            namespace_end()
            target("root_app")
                add_deps("lib")
            target_end()
            """.trimIndent(),
        )

        val calls = addDepsCalls(file)
        assertEquals(2, calls.size)
        assertEquals(
            DeclarationKey("target", listOf("p"), "lib"),
            XMakeDeclarations.keyForReference(stringsWithin(calls[0]).single()),
        )
        assertNull(XMakeDeclarations.keyForReference(stringsWithin(calls[1]).single()))
        assertTrue(DeclarationKey("target", listOf("p"), "lib") in XMakeDeclarations.keys(file, "target"))
    }

    fun testRootQualifiedDeclarationAndReferenceResolveToEachOther() {
        val file = configureXMakeLua(
            """
            target("a::lib")
            target_end()
            target("app")
                add_deps("a::lib")
            target_end()
            """.trimIndent(),
        )
        val declaration = targetDeclaration(file, "a::lib")
        val expected = DeclarationKey("target", listOf("a"), "lib")

        assertEquals(expected, XMakeDeclarations.keyForDeclaration(declaration))
        assertEquals(expected, XMakeDeclarations.keyForReference(stringsWithin(addDepsCalls(file).single()).single()))
        assertEquals("a::base", XMakeDeclarations.renamedContent(declaration, "base"))
        assertEquals("a::base", XMakeDeclarations.renamedContent("a::lib", "base"))
        assertTrue("lib" in XMakeDeclarations.shortNames(file, "target"))
        assertFalse("a::lib" in XMakeDeclarations.shortNames(file, "target"))
    }

    fun testMissingQualifiedNameFallsBackToTheCurrentNamespace() {
        val file = configureXMakeLua(
            """
            namespace("p")
                target("c::lib")
                target_end()
                target("app")
                    add_deps("c::lib")
                target_end()
            namespace_end()
            """.trimIndent(),
        )
        val expected = DeclarationKey("target", listOf("p", "c"), "lib")

        val declaration = targetDeclaration(file, "c::lib")
        assertEquals(expected, XMakeDeclarations.keyForDeclaration(declaration))
        assertEquals(expected, XMakeDeclarations.keyForReference(stringsWithin(addDepsCalls(file).single()).single()))
    }

    fun testNamesDoNotSearchParentOrChildNamespaces() {
        val file = configureXMakeLua(
            """
            namespace("p")
                target("parent")
                target_end()
                target("a::lib")
                target_end()
                namespace("q")
                    target("deep")
                        add_deps("parent", "a::lib")
                    target_end()
                namespace_end()
                target("app")
                    add_deps("deep")
                target_end()
            namespace_end()
            """.trimIndent(),
        )

        assertTrue(DeclarationKey("target", listOf("p", "q"), "deep") in XMakeDeclarations.keys(file, "target"))
        val references = addDepsCalls(file).flatMap(::stringsWithin)
        assertEquals(3, references.size)
        for (reference in references) {
            assertTrue(reference.text, XMakeDeclarations.isReferenceString(reference))
            assertNull(reference.text, XMakeDeclarations.keyForReference(reference))
        }
    }

    fun testQualifiedNameUsesTheOriginalNameBeforeTheCurrentNamespace() {
        val file = configureXMakeLua(
            """
            target("a::lib")
            target_end()
            namespace("p")
                target("a::lib")
                target_end()
                target("app")
                    add_deps("a::lib", "b::lib")
                target_end()
            namespace_end()
            target("b::lib")
            target_end()
            """.trimIndent(),
        )

        assertTrue(DeclarationKey("target", listOf("p", "a"), "lib") in XMakeDeclarations.keys(file))
        assertEquals(
            listOf(DeclarationKey("target", listOf("a"), "lib"), DeclarationKey("target", listOf("b"), "lib")),
            stringsWithin(addDepsCalls(file).single()).map(XMakeDeclarations::keyForReference),
        )
    }

    fun testGlobalNameTakesPriorityOverTheCurrentNamespace() {
        val file = configureXMakeLua(
            """
            target("lib")
            target_end()
            namespace("p")
                target("lib")
                target_end()
                target("app")
                    add_deps("lib")
                target_end()
            namespace_end()
            """.trimIndent(),
        )

        val keys = XMakeDeclarations.keys(file, "target")
        assertTrue(DeclarationKey("target", emptyList(), "lib") in keys)
        assertTrue(DeclarationKey("target", listOf("p"), "lib") in keys)
        assertEquals(
            DeclarationKey("target", emptyList(), "lib"),
            XMakeDeclarations.keyForReference(stringsWithin(addDepsCalls(file).single()).single()),
        )
    }

    fun testTableArrayNamesCountButConfigurationFieldsDoNot() {
        val file = configureXMakeLua(
            """
            target("lib")
            target_end()
            target("a")
            target_end()
            target("app")
                add_deps({"lib"})
                add_deps({configs = {"lib"}})
                add_deps("a", {configs = {"a"}})
            target_end()
            """.trimIndent(),
        )
        val calls = addDepsCalls(file)
        assertEquals(3, calls.size)

        val arrayName = stringsWithin(calls[0]).single()
        assertTrue(XMakeDeclarations.isReferenceString(arrayName))
        assertEquals(
            DeclarationKey("target", emptyList(), "lib"),
            XMakeDeclarations.keyForReference(arrayName),
        )

        val configurationOnly = stringsWithin(calls[1]).single()
        assertFalse(XMakeDeclarations.isReferenceString(configurationOnly))
        assertNull(XMakeDeclarations.keyForReference(configurationOnly))

        val mixed = stringsWithin(calls[2])
        assertEquals(2, mixed.size)
        assertTrue(XMakeDeclarations.isReferenceString(mixed[0]))
        assertEquals(
            DeclarationKey("target", emptyList(), "a"),
            XMakeDeclarations.keyForReference(mixed[0]),
        )
        assertFalse(XMakeDeclarations.isReferenceString(mixed[1]))
        assertNull(XMakeDeclarations.keyForReference(mixed[1]))
    }

    fun testOtherNameApisAcceptArrayTablesAndRequireConfsUsesOnlyItsFirstPosition() {
        val file = configureXMakeLua(
            """
            option("fast")
            option_end()
            package("pkg")
            package_end()
            package("other")
            package_end()
            target("app")
                add_options({"fast"})
                add_requireconfs("pkg", "other")
            target_end()
            """.trimIndent(),
        )

        val optionCall = callNamed(file, "add_options").single()
        val optionName = stringsWithin(optionCall).single()
        assertTrue(XMakeDeclarations.isReferenceString(optionName))
        assertEquals(
            DeclarationKey("option", emptyList(), "fast"),
            XMakeDeclarations.keyForReference(optionName),
        )

        val requireConfs = stringsWithin(callNamed(file, "add_requireconfs").single())
        assertEquals(2, requireConfs.size)
        assertTrue(XMakeDeclarations.isReferenceString(requireConfs[0]))
        assertEquals(
            DeclarationKey("package", emptyList(), "pkg"),
            XMakeDeclarations.keyForReference(requireConfs[0]),
        )
        assertFalse(XMakeDeclarations.isReferenceString(requireConfs[1]))
        assertNull(XMakeDeclarations.keyForReference(requireConfs[1]))
    }

    fun testDeadBranchesAndIncludesInUncalledFunctionsDoNotContribute() {
        myFixture.addFileToProject("skipped/xmake.lua", """target("from_hidden") target_end()""")
        val file = configureXMakeLua(
            """
            local function load() includes("skipped") end
            if false then
                target("ghost")
                target_end()
            end
            if nil then
                add_deps("alive")
            end
            target("alive")
            target_end()
            """.trimIndent(),
        )

        assertEquals(listOf("alive"), XMakeDeclarations.shortNames(file, "target"))
        val deadReference = stringsWithin(addDepsCalls(file).single()).single()
        assertFalse(XMakeDeclarations.isReferenceString(deadReference))
        assertNull(XMakeDeclarations.keyForReference(deadReference))
    }

    fun testMalformedQualifiedNamesDoNotBecomeObjectKeys() {
        val file = configureXMakeLua(
            """
            target("::lib")
            target_end()
            target("app")
                add_deps("::lib")
            target_end()
            """.trimIndent(),
        )
        val declaration = targetDeclaration(file, "::lib")
        val reference = stringsWithin(addDepsCalls(file).single()).single()

        assertNull(XMakeDeclarations.keyForDeclaration(declaration))
        assertNull(XMakeDeclarations.keyForReference(reference))
    }

    fun testManyRenamePreviewsStayBoundedAndPreserveCaptureWarnings() {
        val file = configureXMakeLua(
            """
            target("lib")
            target_end()
            target("app")
                add_deps("name-0")
            target_end()
            """.trimIndent(),
        )
        val key = DeclarationKey("target", emptyList(), "lib")

        repeat(200) { index ->
            val impact = XMakeDeclarations.renameImpact(file, key, "name-$index")
            assertEquals(if (index == 0) listOf("name-0") else emptyList(), impact.captured)
        }

        assertTrue(ProjectDeclarationIndex.forPlace(file).renameImpactCacheSize <= 128)
        assertEquals(listOf("name-0"), XMakeDeclarations.renameImpact(file, key, "name-0").captured)
    }

    fun testRepeatedIncludeKeepsOneObjectKey() {
        val sub = myFixture.addFileToProject("sub/xmake.lua", """target("lib") target_end()""")
        val file = configureXMakeLua(
            """
            includes("sub")
            includes("sub")
            """.trimIndent(),
        )

        assertEquals(listOf("lib"), XMakeDeclarations.shortNames(file, "target"))
        val sites = XMakeDeclarations.declarationSites(file)
        assertEquals(2, sites.size)
        assertEquals(
            setOf(DeclarationKey("target", emptyList(), "lib")),
            sites.map { it.key }.toSet(),
        )
        val declaration = PsiTreeUtil.findChildrenOfType(sub, LuaString::class.java).single()
        assertTrue(sites.all { it.source == sub.virtualFile })
        sites.forEach { assertSame(declaration, it.string) }
    }

    fun testTheSameIncludeUnderDifferentNamespacesIsConservativeForRename() {
        val shared = myFixture.addFileToProject(
            "shared/xmake.lua",
            """option("lib") option_end() add_options("lib")""",
        )
        val file = configureXMakeLua(
            """
            namespace("p")
                includes("shared")
            namespace_end()
            namespace("q")
                includes("shared")
            namespace_end()
            """.trimIndent(),
        )
        val sharedCall = PsiTreeUtil.findChildrenOfType(shared, LuaFunctionCall::class.java)
            .single { it.calleeName == "add_options" }
        val reference = stringsWithin(sharedCall).single()
        val impact = XMakeDeclarations.renameImpact(file, DeclarationKey("option", listOf("p"), "lib"), "base")

        assertNull(XMakeDeclarations.keyForReference(reference))
        assertTrue("the same reference under two namespaces must stay ambiguous", "lib" in impact.ambiguous)
        val expected = listOf(DeclarationKey("option", listOf("p"), "lib"), DeclarationKey("option", listOf("q"), "lib"))
        assertEquals(expected, XMakeDeclarations.keys(file))
        val references = XMakeDeclarations.resolvedReferences(shared)
        assertEquals(2, references.size)
        assertEquals(expected.toSet(), references.map { it.key }.toSet())
        for (resolved in references) assertSame(reference, resolved.string)
    }

    private fun addDepsCalls(file: XMakeFile): List<LuaFunctionCall> = callNamed(file, "add_deps")

    private fun callNamed(file: XMakeFile, name: String): List<LuaFunctionCall> =
        PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            .filter { it.calleeName == name }
            .sortedBy { it.textRange.startOffset }

    private fun stringsWithin(call: LuaFunctionCall): List<LuaString> =
        PsiTreeUtil.findChildrenOfType(call, LuaString::class.java)
            .sortedBy { it.textRange.startOffset }

    private fun targetDeclaration(file: XMakeFile, content: String): LuaString {
        for (call in callNamed(file, "target")) {
            val argument = call.arguments.firstOrNull() ?: continue
            val string = when (argument) {
                is LuaString -> argument
                else -> PsiTreeUtil.findChildOfType(argument, LuaString::class.java)
                    ?.takeIf { argument.text.trim() == it.text }
            } ?: continue
            if (LuaStaticStringLiterals.exactUnescapedStaticContentText(string) == content) return string
        }
        error("No target declaration named $content")
    }
}
