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
        val included = DeclarationKey("target", listOf("p"), "lib")
        assertResolvesTo(stringsWithin(calls[0]).single(), included)
        assertUnresolved(stringsWithin(calls[1]).single())
        assertTrue(included in XMakeDeclarations.keys(file, "target"))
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
        assertResolvesTo(stringsWithin(addDepsCalls(file).single()).single(), expected)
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
        assertResolvesTo(stringsWithin(addDepsCalls(file).single()).single(), expected)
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
            assertUnresolved(reference)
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
        val references = stringsWithin(addDepsCalls(file).single())
        assertEquals(2, references.size)
        assertResolvesTo(references[0], DeclarationKey("target", listOf("a"), "lib"))
        assertResolvesTo(references[1], DeclarationKey("target", listOf("b"), "lib"))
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
        val global = DeclarationKey("target", emptyList(), "lib")
        assertTrue(global in keys)
        assertTrue(DeclarationKey("target", listOf("p"), "lib") in keys)
        assertResolvesTo(stringsWithin(addDepsCalls(file).single()).single(), global)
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
        assertResolvesTo(arrayName, DeclarationKey("target", emptyList(), "lib"))

        val configurationOnly = stringsWithin(calls[1]).single()
        assertFalse(XMakeDeclarations.isReferenceString(configurationOnly))
        assertUnresolved(configurationOnly)

        val mixed = stringsWithin(calls[2])
        assertEquals(2, mixed.size)
        assertTrue(XMakeDeclarations.isReferenceString(mixed[0]))
        assertResolvesTo(mixed[0], DeclarationKey("target", emptyList(), "a"))
        assertFalse(XMakeDeclarations.isReferenceString(mixed[1]))
        assertUnresolved(mixed[1])
    }

    fun testRequireConfsNamesPackagesInEveryArgumentButNotInTheTrailingOptions() {
        val file = configureXMakeLua(
            """
            package("pkg")
            package_end()
            package("other")
            package_end()
            package("extra")
            package_end()
            add_requireconfs("pkg", "other", {"extra"}, {configs = {label = "pkg"}})
            """.trimIndent()
        )
        val names = stringsWithin(callNamed(file, "add_requireconfs").single())
        assertEquals(4, names.size)
        for ((string, name) in names.zip(listOf("pkg", "other", "extra"))) {
            assertResolvesTo(string, DeclarationKey("package", emptyList(), name))
        }
        assertFalse(XMakeDeclarations.isReferenceString(names.last()))
        assertUnresolved(names.last())
    }

    fun testNumericFieldsNameDependenciesUnlessTheTableIsOptionsOrExpansionIsDisabled() {
        val file = configureXMakeLua(
            """
            target("lib")
            target("app")
                add_deps({[1] = "lib"})
                add_deps({[2] = "lib"})
                add_deps({[2] = "lib"}, "other")
                add_deps("lib", {"lib"}, {expand = false})
            """.trimIndent()
        )
        val (indexed, options, beforeLast, locked) = addDepsCalls(file).map(::stringsWithin)
        val lib = DeclarationKey("target", emptyList(), "lib")
        assertResolvesTo(indexed.single(), lib)
        assertFalse(XMakeDeclarations.isReferenceString(options.single()))
        assertResolvesTo(beforeLast.first(), lib)
        assertResolvesTo(locked.first(), lib)
        assertFalse(XMakeDeclarations.isReferenceString(locked.last()))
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
        assertUnresolved(deadReference)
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
        assertUnresolved(reference)
    }

    fun testManyRenamePreviewsPreserveCaptureWarnings() {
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

        assertEquals(listOf("name-0"), XMakeDeclarations.renameImpact(file, key, "name-0").captured)
    }

    fun testRenameImpactCacheReusesPreviewsByDeclarationAndNewName() {
        val lib = DeclarationKey("target", emptyList(), "lib")
        val app = DeclarationKey("target", emptyList(), "app")
        val computations = mutableListOf<Pair<DeclarationKey, String>>()
        val cache = RenameImpactCache { key, newName ->
            computations += key to newName
            RenameImpact(listOf(key.name), listOf(newName), emptyList())
        }

        repeat(3) {
            assertEquals(RenameImpact(listOf("lib"), listOf("base"), emptyList()), cache.impactFor(lib, "base"))
        }
        cache.impactFor(app, "base")
        cache.impactFor(app, "main")
        assertEquals(listOf(lib to "base", app to "base", app to "main"), computations)
    }

    fun testRenameImpactCacheRecomputesColdPreviewsBeyondCapacity() {
        val key = DeclarationKey("target", emptyList(), "lib")
        var computations = 0
        val cache = RenameImpactCache { _, _ ->
            computations++
            RenameImpact(emptyList(), emptyList(), emptyList())
        }
        val names = List(RenameImpactCache.MAX_ENTRIES + 1) { "name-$it" }
        names.forEach { cache.impactFor(key, it) }
        assertEquals(names.size, computations)

        names.forEach { cache.impactFor(key, it) }
        assertTrue("At least one cold preview must be recomputed", computations > names.size)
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
        sites.forEach { assertEquals(declaration.textRange, it.string.textRange) }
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

        assertNull(XMakeDeclarations.navigationTarget(reference.project, reference))
        assertTrue("the same reference under two namespaces must stay ambiguous", "lib" in impact.ambiguous)
        val expected = listOf(DeclarationKey("option", listOf("p"), "lib"), DeclarationKey("option", listOf("q"), "lib"))
        assertEquals(expected, XMakeDeclarations.keys(file))
        val site = requireNotNull(ProjectDeclarationIndex.forPlace(shared).referenceAt(reference))
        assertEquals(expected.toSet(), site.targetsByExecution.toSet())
        for (key in expected) assertTrue(XMakeDeclarations.referencesTo(shared, key).isEmpty())
    }

    private fun assertResolvesTo(reference: LuaString, expected: DeclarationKey) {
        val declaration = XMakeDeclarations.declarationSitesOf(reference, expected).first()
        val target = requireNotNull(XMakeDeclarations.navigationTarget(reference.project, reference))
        assertEquals(reference.text, declaration.source, target.containingFile.virtualFile)
        assertEquals(reference.text, declaration.string.textRange, target.textRange)
        val usages = XMakeDeclarations.referencesTo(reference, expected)
        assertTrue(reference.text, usages.any {
            it.source == reference.containingFile.virtualFile && it.string.textRange == reference.textRange
        })
    }

    private fun assertUnresolved(reference: LuaString) {
        assertNull(reference.text, XMakeDeclarations.navigationTarget(reference.project, reference))
        val site = ProjectDeclarationIndex.forPlace(reference).referenceAt(reference)
        assertTrue(reference.text, site?.targetsByExecution.orEmpty().all { it == null })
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
