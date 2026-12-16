package io.xmake.lang.xmake.ide.completion

import com.intellij.openapi.vfs.LocalFileSystem
import io.xmake.lang.XMakeTestCase

class XMakePathArgumentCompletionTest : XMakeTestCase() {

    override fun setUp() {
        super.setUp()
        publishRuntimeApiTypes(
            "target.add_files" to "paths",
            "target.set_targetdir" to "paths",
            "target.add_includedirs" to "paths",
            "target.set_basename" to "values",
        )
    }

    fun testAddFilesListsOnlyDirectChildrenOfTheTypedDirectory() {
        code {
            file("src/main.c", "")
            file("src/util/helper.c", "")
            file("doc/readme.txt", "")
            targetBlock(body = """add_files("src/<caret>")""")
        }.completion {
            shows("src/main.c", "src/util/")
            hides("src/util/helper.c", "doc/readme.txt", "add_files")
        }
    }

    fun testAddFilesInsertsTheDirectoryWithATrailingSlash() {
        code {
            file("src/main.c", "")
            targetBlock(body = """add_files("sr<caret>")""")
        }.completionInsertion {
            documentContains("""add_files("src/")""")
            caretAfterFirst("src/")
        }
    }

    fun testPathRegistrationAlsoAppliesToSetters() {
        code {
            file("doc/readme.txt", "")
            targetBlock(body = """set_targetdir("do<caret>")""")
        }.completionInsertion {
            documentContains("""set_targetdir("doc/")""")
        }
    }

    fun testInstanceAddUsesThePathTypeOfIncludedirs() {
        code {
            file("src/main.c", "")
            file("doc/readme.txt", "")
            targetHook(body = """target:add("includedirs", "<caret>")""")
        }.completion {
            shows("src/", "doc/")
            hides("xmake.lua")
        }
    }

    fun testPlainValuesDoNotOfferMatchingDirectories() {
        code {
            file("src/main.c", "")
            targetBlock(body = """set_basename("sr<caret>")""")
        }.completion {
            empty()
        }
    }

    fun testTargetPathRegistrationDoesNotApplyInAnOption() {
        code {
            file("src/main.c", "")
            """
            option("demo")
                add_files("sr<caret>")
            option_end()
            """
        }.completion {
            empty()
        }
    }

    fun testProjectDirInAnIncludedScriptUsesTheProjectRoot() {
        code {
            file("xmake.lua", """includes("sub")""")
            file("src/main.c", "")
            file("sub/src/lib.c", "")
            script("sub/xmake.lua", """add_files("$(projectdir)/src/<caret>")""")
        }.completionInsertion {
            documentIs("""add_files("$(projectdir)/src/main.c")""")
        }
    }

    fun testScriptDirInAnIncludedScriptUsesTheScriptDirectory() {
        code {
            file("xmake.lua", """includes("sub")""")
            file("src/main.c", "")
            file("sub/src/lib.c", "")
            script("sub/xmake.lua", """add_files("$(scriptdir)/src/<caret>")""")
        }.completionInsertion {
            documentIs("""add_files("$(scriptdir)/src/lib.c")""")
        }
    }

    fun testUnknownMacroDoesNotFallBackToTheScriptDirectory() {
        code {
            file("src/main.c", "")
            """add_files("$(builddir)/sr<caret>")"""
        }.completion {
            empty()
        }
    }

    fun testUnclosedPathAfterAnotherCallOnTheSameLine() {
        code {
            file("src/main.c", "")
            file("doc/readme.txt", "")
            targetBlock(body = """add_files("src/main.c") add_files("$(projectdir)/<caret>""")
        }.completion {
            shows("$(projectdir)/src/", "$(projectdir)/doc/")
            hides("$(projectdir)/src/main.c", "$(projectdir)/xmake.lua", "add_files", "target_end")
        }
    }

    fun testAbsolutePathUsesTheLocalFileSystem() {
        // The fixture's in-memory files have no absolute path on the host.
        val base = temporaryDirectory("xmake-abs")
        base.resolve("src").mkdir()
        base.resolve("readme.txt").writeText("")
        val directory = base.invariantSeparatorsPath
        requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(base)).refresh(false, true)

        code { """add_files("$directory/s<caret>")""" }.completionInsertion {
            documentIs("""add_files("$directory/src/")""")
        }
    }
}
