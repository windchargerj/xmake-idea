package io.xmake.lang.xmake.analysis.validation.identifier

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiManager
import io.xmake.lang.XMakeTestCase
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakeInstallLayout
import java.io.File
import java.nio.file.Files

class UnjudgedDescriptionFilesTest : XMakeTestCase() {

    /** The files of an xmake installation, told apart by where they lie under its program
     *  directory: xmake runs the ones under `modules` and `core` as scripts and loads the ones
     *  under `platforms` and `languages` as one scope each; a theme file opens its scope by
     *  name, wherever it lies; the rest are descriptions. */
    fun testTheFilesOfTheInstallationAreToldApartByWhereTheyLie() {
        val files = listOf(
            "platforms/windows/xmake.lua" to true,
            "platforms/android/xmake.lua" to true,
            "languages/c++/xmake.lua" to true,
            "languages/c/xmake.lua" to true,
            "modules/package/tools/xmake.lua" to true,
            "core/base/xmake.lua" to true,
            "core/sandbox/modules/xmake.lua" to true,
            "themes/dark/xmake.lua" to true,
            "rules/cuda/xmake.lua" to false,
            "toolchains/clang/xmake.lua" to false,
            "toolchains/msvc/xmake.lua" to false,
            "actions/build/xmake.lua" to false,
            "actions/test/xmake.lua" to false,
        )
        // Only the theme opens its scope here: the place alone tells the others.
        val programDirectory = publishInstallation(
            *files.map { (path, unjudged) -> path to (if (unjudged && path.startsWith("themes/")) "theme(\"dark\")" else "") }.toTypedArray(),
        )

        files.forEach { (path, unjudged) ->
            val psi = requireNotNull(
                LocalFileSystem.getInstance().refreshAndFindFileByIoFile(File(programDirectory, path))
                    ?.let { PsiManager.getInstance(project).findFile(it) },
            ) { "no PSI for $path" }

            assertEquals(path, unjudged, UnjudgedDescriptionFiles.holds(psi))
        }
    }

    fun testGlobalModuleFilesAreUnjudgedUnlessXmakeLoadedThemAsDescriptionFiles() {
        val root = Files.createTempDirectory("xmake-global-module-").toFile()
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        try {
            val programDirectory = File(root, "program")
            val globalDirectory = File(root, "global")
            val moduleScript = File(globalDirectory, "modules/mytool/xmake.lua").apply {
                parentFile.mkdirs()
                writeText("function main() end")
            }
            val modulePsi = requireNotNull(
                LocalFileSystem.getInstance().refreshAndFindFileByIoFile(moduleScript)
                    ?.let { PsiManager.getInstance(project).findFile(it) },
            )

            publishXMakeApis(
                XMakeApis(
                    installLayout = XMakeInstallLayout(
                        programDirectory = programDirectory.path,
                        globalDirectory = globalDirectory.path,
                    ),
                ),
            )
            assertTrue(UnjudgedDescriptionFiles.holds(modulePsi))

            publishXMakeApis(
                XMakeApis(
                    installLayout = XMakeInstallLayout(
                        programDirectory = programDirectory.path,
                        globalDirectory = globalDirectory.path,
                    ),
                    descriptionFiles = listOf(moduleScript.path),
                ),
            )
            assertFalse(UnjudgedDescriptionFiles.holds(modulePsi))
        } finally {
            root.deleteRecursively()
        }
    }

    fun testUsesCatalogProgramDirectoryWhenReadyAndUpdatesWhenSnapshotChanges() {
        val root = Files.createTempDirectory("xmake-unjudged-catalog-").toFile()
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        try {
            val programDirectory = File(root, "portable/share/xmake")
            val otherDirectory = File(root, "other/share/xmake")
            val moduleScript = File(programDirectory, "modules/package/tools/xmake.lua").apply {
                parentFile.mkdirs()
                writeText("function main() end")
            }
            val coreScript = File(programDirectory, "core/base/xmake.lua").apply {
                parentFile.mkdirs()
                writeText("function main() end")
            }
            val ruleFile = File(programDirectory, "rules/demo/xmake.lua").apply {
                parentFile.mkdirs()
                writeText("rule(\"demo\")\nrule_end()")
            }
            val modulePsi = requireNotNull(
                LocalFileSystem.getInstance().refreshAndFindFileByIoFile(moduleScript)
                    ?.let { PsiManager.getInstance(project).findFile(it) },
            )
            val corePsi = requireNotNull(
                LocalFileSystem.getInstance().refreshAndFindFileByIoFile(coreScript)
                    ?.let { PsiManager.getInstance(project).findFile(it) },
            )
            val rulePsi = requireNotNull(
                LocalFileSystem.getInstance().refreshAndFindFileByIoFile(ruleFile)
                    ?.let { PsiManager.getInstance(project).findFile(it) },
            )

            // Before the snapshot names this installation, files under it are judged normally.
            assertFalse(UnjudgedDescriptionFiles.holds(modulePsi))

            publishXMakeApis(
                XMakeApis(
                    installLayout = XMakeInstallLayout(programDirectory = programDirectory.path),
                ),
            )

            assertTrue(UnjudgedDescriptionFiles.holds(modulePsi))
            assertTrue(UnjudgedDescriptionFiles.holds(corePsi))
            assertFalse(UnjudgedDescriptionFiles.holds(rulePsi))

            publishXMakeApis(
                XMakeApis(
                    installLayout = XMakeInstallLayout(programDirectory = otherDirectory.path),
                ),
            )

            assertFalse(UnjudgedDescriptionFiles.holds(modulePsi))
        } finally {
            root.deleteRecursively()
        }
    }
}
