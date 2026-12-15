package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiDirectory
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiReference
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.modules.ModuleSearchFilesystemPaths
import java.io.File

/** The module path of `import(...)`: a reference to what xmake finds for it, found the way the
 *  analysis reads the module. */
class XMakeImportReferenceTest : XMakeTestCase() {

    fun testAModuleBesideTheScriptResolvesToItsFile() {
        val target = myFixture.addFileToProject("refs/hello.lua", "function greet()\nend\n")
        configureSource("refs/xmake.lua", "import(\"hel<caret>lo\")")

        val reference = requireNotNull(referenceAtCaret())
        assertEquals("hello", reference.canonicalText)
        val path = reference.element.text.substring(reference.rangeInElement.startOffset, reference.rangeInElement.endOffset)
        assertEquals("hello", path)
        val resolved = requireNotNull(reference.resolve() as? PsiFile)
        assertEquals(target.virtualFile.url, resolved.virtualFile?.url)
    }

    fun testAModuleOfTheInstallationResolvesToItsFileThere() {
        val installation = publishInstallationWithCoreModules()
        val target = File(installation, "core/sandbox/modules/import/core/base/json.lua")
        configureSource("refs/xmake.lua", "import(\"core.base.js<caret>on\")")

        val resolved = requireNotNull(referenceAtCaret()?.resolve() as? PsiFile)
        assertEquals(ModuleSearchFilesystemPaths.normalizePath(target.path), resolved.virtualFile?.path)
    }

    /** A directory the description adds is searched where a script imports from, as
     *  `core/sandbox/modules/import/core/sandbox/module.lua` searches it. */
    fun testAModuleDirectoryTheDescriptionAddsIsSearched() {
        val target = myFixture.addFileToProject("refs/modules/tools/build.lua", "function make()\nend\n")
        myFixture.addFileToProject("refs/xmake.lua", "add_moduledirs(\"modules\")\n")
        configureSource("refs/src/xmake.lua", "import(\"tools.buil<caret>d\")")

        val resolved = requireNotNull(referenceAtCaret()?.resolve() as? PsiFile)
        assertEquals(target.virtualFile.url, resolved.virtualFile?.url)
    }

    /** A module that is a directory loads every `.lua` file under it: the reference names the
     *  directory. */
    fun testADirectoryModuleResolvesToItsDirectory() {
        val part = myFixture.addFileToProject("refs/lib/part.lua", "return 1")
        configureSource("refs/xmake.lua", "import(\"li<caret>b\")")

        val resolved = requireNotNull(referenceAtCaret()?.resolve() as? PsiDirectory)
        assertEquals(part.virtualFile.parent.url, resolved.virtualFile.url)
    }

    fun testInheritLoadsWhatImportLoads() {
        val target = myFixture.addFileToProject("refs/hello.lua", "function greet()\nend\n")
        configureSource("refs/xmake.lua", "inherit(\"hel<caret>lo\")")

        val resolved = requireNotNull(referenceAtCaret()?.resolve() as? PsiFile)
        assertEquals(target.virtualFile.url, resolved.virtualFile?.url)
    }

    fun testAPathXmakeFindsNothingForResolvesToNothing() {
        myFixture.addFileToProject("refs/hello.lua", "function greet()\nend\n")
        configureSource("refs/xmake.lua", "import(\"missing\")\nimport(\"hello\", {nolocal = true})")

        assertEquals(listOf(1, 1), referencesPerString())
        myFixture.file.findElementAt(myFixture.file.text.indexOf("missing"))!!.let {
            assertNull(it.references.single().resolve())
        }
        myFixture.file.findElementAt(myFixture.file.text.lastIndexOf("hello"))!!.let {
            assertNull(it.references.single().resolve())
        }
    }

    /** The reference belongs to the module path alone: a string of the options table carries
     *  none, and neither does a call of another name or of a local that shadows `import`. */
    fun testOnlyTheModulePathCarriesTheReference() {
        myFixture.addFileToProject("refs/hello.lua", "function greet()\nend\n")
        configureSource("refs/xmake.lua", "import(\"hello\", {alias = \"name\"})")

        assertEquals(listOf(1, 0), referencesPerString())

        configureSource("other/xmake.lua", "myimport(\"hello\")")
        assertEquals(listOf(0), referencesPerString())

        configureSource(
            "shadowed/xmake.lua",
            """
            local import = function (path) end
            import("hello")
            """.trimIndent(),
        )
        assertEquals(listOf(0), referencesPerString())
    }

    fun testAModuleImportedInAScriptScopeResolvesTheSameWay() {
        val target = myFixture.addFileToProject("refs/hello.lua", "function greet()\nend\n")
        configureSource(
            "refs/xmake.lua",
            """
            target("demo")
                on_load(function (target)
                    import("hel<caret>lo")
                end)
            target_end()
            """.trimIndent(),
        )

        val resolved = requireNotNull(referenceAtCaret()?.resolve() as? PsiFile)
        assertEquals(target.virtualFile.url, resolved.virtualFile?.url)
    }

    private fun referencesPerString(): List<Int> =
        PsiTreeUtil.findChildrenOfType(myFixture.file, LuaString::class.java).map { it.firstChild.references.size }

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
