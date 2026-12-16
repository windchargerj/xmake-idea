package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.psi.PsiReference
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.analysis.modules.ModuleSearchFilesystemPaths
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakeInstallLayout
import java.io.File
import java.nio.file.Files

class XMakeIncludeReferenceTest : XMakeTestCase() {

    fun testExplicitIncludeStringResolvesToFile() {
        val target = myFixture.addFileToProject("refs/first.lua", "return true")
        configureSource("refs/xmake.lua", "includes(\"fir<caret>st.lua\")")

        val reference = requireNotNull(referenceAtCaret())

        assertEquals("first.lua", reference.canonicalText)
        val resolved = requireNotNull(reference.resolve() as? PsiFile)
        assertEquals("first.lua", resolved.name)
        assertEquals(target.virtualFile.url, resolved.virtualFile?.url)
    }

    fun testDirectoryIncludeStringResolvesToDirectoryProjectFile() {
        val target = myFixture.addFileToProject("refs/nested/xmake.lua", "target('nested')")
        configureSource("refs/xmake.lua", "includes(\"nes<caret>ted\")")

        val reference = requireNotNull(referenceAtCaret())

        assertEquals("nested", reference.canonicalText)
        val resolved = requireNotNull(reference.resolve() as? PsiFile)
        assertEquals(target.virtualFile.url, resolved.virtualFile?.url)
    }

    fun testLongBracketIncludeStringResolvesToFile() {
        val target = myFixture.addFileToProject("refs/first.lua", "return true")
        configureSource("refs/xmake.lua", "includes([[fir<caret>st.lua]])")

        val reference = requireNotNull(referenceAtCaret())

        assertEquals("first.lua", reference.canonicalText)
        val resolved = requireNotNull(reference.resolve() as? PsiFile)
        assertEquals("first.lua", resolved.name)
        assertEquals(target.virtualFile.url, resolved.virtualFile?.url)
    }

    fun testIncludeReferenceOffersSiblingVariants() {
        myFixture.addFileToProject("refs/second.lua", "return true")
        myFixture.addFileToProject("refs/nested/xmake.lua", "target('nested')")
        configureSource("refs/xmake.lua", "includes(\"se<caret>\")")

        val reference = requireNotNull(myFixture.file.findReferenceAt(myFixture.caretOffset))
        assertEquals(listOf("nested/", "second.lua"), reference.variants.toList())
    }

    fun testMissingAndUnsupportedStaticPathsDoNotResolve() {
        listOf(
            "missing.lua",
            "src/*.lua",
            "/absolute.lua",
            "@builtin/missing",
        ).forEachIndexed { index, path ->
            configureSource("invalid/$index/xmake.lua", "includes(\"$path\")")

            assertNull("path=$path", referenceOfTheOnlyString().resolve())
        }
    }

    /** `*` covers one directory name, as in xmake's `os.files`: `src/c/notes.lua` is no match. */
    fun testWildcardIncludeStringResolvesToEveryMatchedFile() {
        val first = myFixture.addFileToProject("wild/src/a/xmake.lua", "target('a')")
        val second = myFixture.addFileToProject("wild/src/b/xmake.lua", "target('b')")
        myFixture.addFileToProject("wild/src/c/notes.lua", "return true")
        configureSource("wild/xmake.lua", "includes(\"src/*/xma<caret>ke.lua\")")

        assertEquals(
            listOf(first.virtualFile.url, second.virtualFile.url),
            resolvedUrls(referenceAtCaret()),
        )
    }

    /** `**` covers any number of directory levels. After a separator it is at least one, so it
     *  does not reach the file right there; before a name it may be none. */
    fun testRecursiveWildcardIncludeStringReachesEveryDepth() {
        val shallow = myFixture.addFileToProject("deep/tree/src/xmake.lua", "target('shallow')")
        val nested = myFixture.addFileToProject("deep/tree/src/a/xmake.lua", "target('nested')")
        val deep = myFixture.addFileToProject("deep/tree/src/a/b/c/xmake.lua", "target('deep')")
        myFixture.addFileToProject("deep/tree/outside/xmake.lua", "target('outside')")

        configureSource("deep/one/xmake.lua", "includes(\"../tree/src/**/xma<caret>ke.lua\")")
        assertEquals(
            listOf(deep.virtualFile.url, nested.virtualFile.url),
            resolvedUrls(referenceAtCaret()),
        )

        configureSource("deep/two/xmake.lua", "includes(\"../tree/src/**<caret>.lua\")")
        assertEquals(
            listOf(deep.virtualFile.url, nested.virtualFile.url, shallow.virtualFile.url),
            resolvedUrls(referenceAtCaret()),
        )
    }

    /** `?` is no wildcard to xmake, and `|` separates exclusions whose matching the IDE has not
     *  established; it follows neither. */
    fun testQuestionMarkAndExclusionPatternsDoNotResolve() {
        val target = myFixture.addFileToProject("marks/src/a/xmake.lua", "target('a')")
        val paths = listOf("src/*/xmake.lua", "src/?/xmake.lua", "src/*/xmake.lua|src/other/**")
        configureSource("marks/xmake.lua", paths.joinToString("\n") { "includes(\"$it\")" })
        for ((index, path) in paths.withIndex()) {
            val offset = myFixture.file.text.indexOf("\"$path\"") + 1
            val reference = requireNotNull(myFixture.file.findReferenceAt(offset))
            assertEquals(path, reference.canonicalText)
            val expected = if (index == 0) listOf(target.virtualFile.url) else emptyList()
            assertEquals(path, expected, resolvedUrls(reference))
            if (index != 0) assertNull(path, reference.resolve())
        }
    }

    fun testIncludeTracksFileCreationAndDeletionWithoutEditingTheSource() {
        configureSource("refresh/xmake.lua", """includes("ch<caret>ild.lua")""")
        val reference = requireNotNull(referenceAtCaret() as? PsiPolyVariantReference)
        assertNull(reference.resolve())
        val child = myFixture.addFileToProject("refresh/child.lua", "return true")
        val result = reference.multiResolve(false).single()
        assertTrue(result.isValidResult)
        assertEquals(child, result.element)
        assertTrue(reference.isReferenceTo(child))
        WriteCommandAction.runWriteCommandAction(project) { child.delete() }
        assertFalse(result.isValidResult)
        assertNull(reference.resolve())
        assertTrue(reference.multiResolve(false).isEmpty())
    }

    fun testOnlyThePositionalPathOwnsAReferenceEvenWhenAFieldRepeatsIt() {
        val child = myFixture.addFileToProject("paths/a.lua", "return true")
        configureSource("paths/xmake.lua", """includes({"a.<caret>lua", ["a.lua"] = "a.lua"})""")
        assertEquals(child.virtualFile.url, resolvedFileUrl())
        val strings = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaString::class.java).sortedBy { it.textOffset }
        assertEquals(listOf(1, 0, 0), strings.map { it.firstChild.references.size })
    }

    /** xmake's `add_subdirs` and `add_subfiles` load what `includes` loads, with a deprecation
     *  warning. */
    fun testAddSubdirsAndAddSubfilesStringsResolveLikeIncludes() {
        val file = myFixture.addFileToProject("aliases/one/first.lua", "return true")
        val project = myFixture.addFileToProject("aliases/two/nested/xmake.lua", "target('nested')")

        configureSource("aliases/one/xmake.lua", "add_subfiles(\"fir<caret>st.lua\")")
        assertEquals(file.virtualFile.url, resolvedFileUrl())

        configureSource("aliases/two/xmake.lua", "add_subdirs(\"nes<caret>ted\")")
        assertEquals(project.virtualFile.url, resolvedFileUrl())
    }

    /** xmake loads, for each directory `add_plugindirs` names, the `xmake.lua` of each directory
     *  under it, and nothing deeper (`core/project/project.lua`, `_api_add_plugindirs`). */
    fun testAddPlugindirsStringResolvesToEachPluginProjectFile() {
        val alpha = myFixture.addFileToProject("plug/plugins/alpha/xmake.lua", "target('alpha')")
        val beta = myFixture.addFileToProject("plug/plugins/beta/xmake.lua", "target('beta')")
        myFixture.addFileToProject("plug/plugins/beta/inner/xmake.lua", "target('inner')")
        configureSource("plug/xmake.lua", "add_plugindirs(\"plug<caret>ins\")")

        assertEquals(
            listOf(alpha.virtualFile.url, beta.virtualFile.url),
            resolvedUrls(referenceAtCaret()),
        )
    }

    /** xmake joins the items of a table argument into the list of paths it loads. */
    fun testTableArgumentItemsResolveLikeIncludes() {
        val file = myFixture.addFileToProject("lists/one/first.lua", "return true")
        myFixture.addFileToProject("lists/two/first.lua", "return true")
        val project = myFixture.addFileToProject("lists/two/nested/xmake.lua", "target('nested')")

        configureSource("lists/one/xmake.lua", "includes({\"fir<caret>st.lua\", \"nested\"})")
        assertEquals(file.virtualFile.url, resolvedFileUrl())

        configureSource("lists/two/xmake.lua", "includes({\"first.lua\", \"nes<caret>ted\"})")
        assertEquals(project.virtualFile.url, resolvedFileUrl())
    }

    /** xmake joins the items of a table into the list of paths it loads, a repeated one included
     *  (`core/base/table.lua`, `table.join`). */
    fun testARepeatedTableItemStillResolves() {
        val file = myFixture.addFileToProject("repeat/a.lua", "return true")
        configureSource("repeat/xmake.lua", "includes({\"a.lua\", \"a.<caret>lua\"})")

        assertEquals(file.virtualFile.url, resolvedFileUrl())
    }

    /** `@builtin/` names a file of the xmake installation: `@builtin/check` is
     *  `includes/check/xmake.lua` under its program directory, where the catalog names no
     *  directory of its own for them. */
    fun testBuiltinIncludeStringResolvesUnderTheIncludesOfTheProgramDirectory() {
        val check = File(publishInstallation("includes/check/xmake.lua" to "function check() end"), "includes/check/xmake.lua")

        configureSource("builtin/xmake.lua", "includes(\"@builtin/chec<caret>k\")")

        val resolved = requireNotNull(resolvedFile())
        assertEquals("xmake.lua", resolved.name)
        assertEquals(ModuleSearchFilesystemPaths.normalizePath(check.path), resolved.virtualFile?.path)
    }

    fun testBuiltinIncludeResolvesUnderCatalogIncludesDirectoryAndFollowsSnapshotUpdates() {
        val root = Files.createTempDirectory("xmake-builtin-includes-").toFile()
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        try {
            val firstIncludes = File(root, "first/share/xmake/includes")
            val firstXpack = File(firstIncludes, "xpack/xmake.lua").apply {
                parentFile.mkdirs()
                writeText("function xpack_first() end")
            }
            val secondIncludes = File(root, "second/share/xmake/includes")
            val secondXpack = File(secondIncludes, "xpack/xmake.lua").apply {
                parentFile.mkdirs()
                writeText("function xpack_second() end")
            }
            assertNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(firstXpack))
            assertNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(secondXpack))

            publishXMakeApis(
                XMakeApis(
                    installLayout = XMakeInstallLayout(
                        programDirectory = File(root, "first/share/xmake").path,
                        builtinIncludesDirectory = firstIncludes.path,
                    ),
                ),
            )

            val source = configureSource("builtin-catalog/xmake.lua", "includes(\"@builtin/xpa<caret>ck\")")
            val firstResolved = requireNotNull(resolvedFile())
            assertEquals(ModuleSearchFilesystemPaths.normalizePath(firstXpack.path), firstResolved.virtualFile?.path)
            assertTrue(
                requireNotNull(DescriptionModel.forPlace(source)).files.any {
                    it.virtualFile.path == ModuleSearchFilesystemPaths.normalizePath(firstXpack.path)
                },
            )

            publishXMakeApis(
                XMakeApis(
                    installLayout = XMakeInstallLayout(
                        programDirectory = File(root, "second/share/xmake").path,
                        builtinIncludesDirectory = secondIncludes.path,
                    ),
                ),
            )

            val secondResolved = requireNotNull(resolvedFile())
            assertEquals(ModuleSearchFilesystemPaths.normalizePath(secondXpack.path), secondResolved.virtualFile?.path)
            assertTrue(
                requireNotNull(DescriptionModel.forPlace(source)).files.any {
                    it.virtualFile.path == ModuleSearchFilesystemPaths.normalizePath(secondXpack.path)
                },
            )

            // An empty mapped layout (such as SSH) stays silent instead of falling back to the host installation.
            publishXMakeApis(XMakeApis(installLayout = XMakeInstallLayout()))
            assertNull(resolvedFile())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun resolvedFile(): PsiFile? = referenceAtCaret()?.resolve() as? PsiFile

    private fun resolvedFileUrl(): String? = resolvedFile()?.virtualFile?.url

    private fun resolvedUrls(reference: PsiReference?): List<String> =
        (reference as PsiPolyVariantReference).multiResolve(false).mapNotNull { result ->
            (result.element as? PsiFile)?.virtualFile?.url
        }

    fun testScriptPhaseAndShadowedIncludesDoNotOwnReferences() {
        myFixture.addFileToProject("script/child.lua", "return true")
        configureSource(
            "script/xmake.lua",
            """
            target("demo")
                on_load(function (target)
                    includes("ch<caret>ild.lua")
                end)
            target_end()
            """.trimIndent(),
        )

        assertNull(referenceAtCaret())

        configureSource(
            "shadowed/xmake.lua",
            """
            local includes = function() end
            includes("ch<caret>ild.lua")
            """.trimIndent(),
        )

        assertNull(referenceAtCaret())
    }

    /** The reference of the one string of the file. The leaf of the string carries the
     *  reference, the string node does not. */
    private fun referenceOfTheOnlyString(): PsiReference {
        val string = requireNotNull(PsiTreeUtil.findChildrenOfType(myFixture.file, LuaString::class.java).singleOrNull())
        return requireNotNull(string.firstChild.references.singleOrNull())
    }

    private fun configureSource(path: String, text: String): PsiFile {
        val source = myFixture.addFileToProject(path, text)
        myFixture.configureFromExistingVirtualFile(source.virtualFile)
        return myFixture.file
    }

    private fun referenceAtCaret(): PsiReference? {
        val offset = myFixture.caretOffset
        return myFixture.file.findReferenceAt(offset)
            ?: myFixture.file.findReferenceAt((offset - 1).coerceAtLeast(0))
    }
}
