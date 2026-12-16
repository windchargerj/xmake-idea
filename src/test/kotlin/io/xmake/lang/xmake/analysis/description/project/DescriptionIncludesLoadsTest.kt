package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Computable
import com.intellij.openapi.vfs.VFileProperty
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightVirtualFile
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.modules.ModuleSearchFilesystemPaths
import java.io.File
import java.util.concurrent.TimeUnit

class DescriptionIncludesLoadsTest : XMakeTestCase() {

    /** xmake evaluates every argument and loads what it gets, warning on a path no file matches
     *  and going on (`core/base/interpreter.lua`, `api_builtin_includes`). One argument the IDE
     *  cannot expand therefore hides only itself, while remaining visible as unknown. */
    fun testAnArgumentThatNamesNothingHidesOnlyItself() {
        val first = myFixture.addFileToProject("mixed/first.lua", "return true").virtualFile
        val later = myFixture.addFileToProject("mixed/later.lua", "return true").virtualFile
        val source = configureProjectFile(
            "mixed/xmake.lua",
            "includes(\"first.lua\", dynamic, \"later.lua\")",
        )

        val loads = loadsOf(source)

        assertEquals(listOf(0, 1, 2), loads.map { it.argumentIndex })
        assertEquals(listOf("first.lua", null, "later.lua"), loads.map { it.pathText })
        assertEquals(
            listOf(listOf(first.path), emptyList(), listOf(later.path)),
            loads.map { it.files.map { f -> f.path } },
        )
        assertTrue(loads[0].outcome is IncludePathResolver.Outcome.Matched)
        assertEquals(
            IncludePathResolver.UnknownReason.DYNAMIC_ARGUMENT,
            (loads[1].outcome as IncludePathResolver.Outcome.Unknown).reason,
        )
        assertTrue(loads[2].outcome is IncludePathResolver.Outcome.Matched)
    }

    fun testATableArgumentLoadsEachPositionalItem() {
        val first = myFixture.addFileToProject("lists/first.lua", "return true").virtualFile
        val second = myFixture.addFileToProject("lists/second.lua", "return true").virtualFile
        val source = configureProjectFile("lists/xmake.lua", "includes({\"first.lua\", \"second.lua\"})")

        val loads = loadsOf(source)

        assertEquals(listOf(0, 0), loads.map { it.argumentIndex })
        assertEquals(listOf("first.lua", "second.lua"), loads.map { it.pathText })
        assertEquals(first.path, loads[0].files.single().path)
        assertEquals(second.path, loads[1].files.single().path)
    }

    fun testADirectorySubpathLoadsItsProjectFile() {
        val nested = myFixture.addFileToProject("dirs/nested/xmake.lua", "target('nested')").virtualFile
        val source = configureProjectFile("dirs/xmake.lua", "includes(\"nested\")")

        val loads = loadsOf(source)

        assertEquals(listOf("nested"), loads.map { it.pathText })
        assertEquals(listOf(nested.path), loads.single().files.map { it.path })
    }

    /** A missing literal file is a definite no-match, distinct from a missing parent directory. */
    fun testAMissingFileInAnExistingDirectoryNamesNoLoad() {
        myFixture.addFileToProject("missing/first.lua", "return true")
        val source = configureProjectFile(
            "missing/xmake.lua",
            "includes(\"missing.lua\", \"first.lua\")",
        )

        val loads = loadsOf(source)

        assertEquals(listOf(0, 1), loads.map { it.argumentIndex })
        assertEquals(
            IncludeFilePattern.NoMatchReason.NO_FILES,
            (loads[0].outcome as IncludePathResolver.Outcome.NoMatch).reason,
        )
        assertTrue(loads[1].outcome is IncludePathResolver.Outcome.Matched)
    }

    /** A missing intermediate directory is another definite reason: it is not a wildcard the IDE
     *  failed to expand. */
    fun testAMissingIntermediateDirectoryIsReportedSeparately() {
        val source = configureProjectFile("missing-dir/xmake.lua", "includes(\"absent/child\")")

        val load = loadsOf(source).single()

        assertEquals("absent/child", load.pathText)
        assertEquals(
            IncludeFilePattern.NoMatchReason.MISSING_DIRECTORY,
            (load.outcome as IncludePathResolver.Outcome.NoMatch).reason,
        )
    }

    /** A malformed wildcard is unknown, not a proof that xmake would load nothing. */
    fun testAnInvalidWildcardIsUnknown() {
        val source = configureProjectFile("invalid/xmake.lua", "includes(\"child?.lua\")")

        val load = loadsOf(source).single()

        assertEquals("child?.lua", load.pathText)
        assertEquals(
            IncludePathResolver.UnknownReason.INVALID_PATH,
            (load.outcome as IncludePathResolver.Outcome.Unknown).reason,
        )
    }

    /** The read budget is not silently treated as "nothing matches"; it is unknown. */
    fun testAReadBudgetExceededIsUnknown() {
        myFixture.addFileToProject("budget/child.lua", "return true")
        val source = configureProjectFile("budget/xmake.lua", "includes(\"child*.lua\")")
        val directory = source.virtualFile!!.parent

        val result = IncludeFilePattern.filesIn(
            project,
            directory,
            "child*.lua",
            maxReadEntries = 0,
        )

        assertEquals(
            IncludeFilePattern.UnknownReason.READ_LIMIT_EXCEEDED,
            (result as IncludeFilePattern.Result.Unknown).reason,
        )
    }

    fun testRecursiveWildcardSkipsCircularLinksButFollowsOtherDirectoryLinks() {
        val match = LightVirtualFile("nested.lua")
        fun link(name: String, circular: Boolean) = object : LightVirtualFile(name) {
            override fun isDirectory() = true
            override fun `is`(property: VFileProperty) = property == VFileProperty.SYMLINK
            override fun isRecursiveOrCircularSymlink() = circular
            override fun getChildren(): Array<VirtualFile> {
                check(!circular) { "A circular link must never be expanded" }
                return arrayOf(match)
            }
        }
        val root = object : LightVirtualFile("root") {
            override fun isDirectory() = true
            override fun getChildren(): Array<VirtualFile> = arrayOf(link("loop", true), link("vendor", false))
        }

        val result = IncludeFilePattern.filesIn(project, root, "**/*.lua", maxReadEntries = 3)
        assertEquals(IncludeFilePattern.Result.Matched(listOf(match)), result)
    }

    fun testWildcardChecksCancellationWhileScanningFilesInOneDirectory() {
        val indicator = EmptyProgressIndicator()
        val root = object : LightVirtualFile("root") {
            override fun isDirectory() = true
            override fun getChildren(): Array<VirtualFile> {
                indicator.cancel()
                return arrayOf(LightVirtualFile("match.lua"))
            }
        }
        try {
            ProgressManager.getInstance().runProcess(
                Computable { IncludeFilePattern.filesIn(project, root, "*.lua") },
                indicator,
            )
            fail("Cancellation after listing the directory must stop the wildcard search")
        } catch (_: ProcessCanceledException) {
            // Expected even if there are no subdirectories.
        }
    }

    fun testAPatternReachingItsOwnFileLeavesThatFileOut() {
        val source = configureProjectFile("self/xmake.lua", "includes(\"*.lua\")")

        val load = loadsOf(source).single()

        assertEquals("*.lua", load.pathText)
        assertEquals(
            IncludeFilePattern.NoMatchReason.CALLER_FILE,
            (load.outcome as IncludePathResolver.Outcome.NoMatch).reason,
        )
    }

    /** `@builtin/<name>` loads `includes/<name>/xmake.lua` under the program directory. */
    fun testABuiltinSubpathLoadsTheIncludesFileOfTheInstallation() {
        val check = File(publishInstallation("includes/check/xmake.lua" to ""), "includes/check/xmake.lua")
        val source = configureProjectFile("builtin/xmake.lua", "includes(\"@builtin/check\")")

        val loads = loadsOf(source)

        assertEquals(listOf(ModuleSearchFilesystemPaths.normalizePath(check.path)), loads.single().files.map { it.path })
    }

    /** xmake loads, for each directory `add_plugindirs` names, the `xmake.lua` of each directory
     *  under it, and nothing deeper (`core/project/project.lua`, `_api_add_plugindirs`). */
    fun testPluginDirectoriesLoadTheProjectFileOfEachDirectoryUnderThem() {
        val alpha = myFixture.addFileToProject("plug/plugins/alpha/xmake.lua", "target('alpha')").virtualFile
        val beta = myFixture.addFileToProject("plug/plugins/beta/xmake.lua", "target('beta')").virtualFile
        myFixture.addFileToProject("plug/plugins/beta/inner/xmake.lua", "target('inner')")
        myFixture.addFileToProject("plug/plugins/gamma/helper.lua", "return true")
        val extra = myFixture.addFileToProject("plug/more/delta/xmake.lua", "target('delta')").virtualFile
        val source = configureProjectFile("plug/xmake.lua", "add_plugindirs(\"plugins\", \"more\")")

        val loads = loadsOf(source)

        assertEquals(listOf(0, 1), loads.map { it.argumentIndex })
        assertEquals(listOf("plugins", "more"), loads.map { it.pathText })
        assertEquals(
            listOf(listOf(alpha.path, beta.path), listOf(extra.path)),
            loads.map { load -> load.files.map { it.path } },
        )
    }

    fun testAShadowedOrForeignCallNamesNoLoads() {
        val source = configureProjectFile(
            "not-applicable/xmake.lua",
            """
            local includes = function() end
            includes("shadowed.lua")
            other("plain.lua")
            """.trimIndent(),
        )

        val calls = PsiTreeUtil.findChildrenOfType(source, LuaFunctionCall::class.java)
        assertEquals(listOf("includes", "other"), calls.map { it.calleeName })
        for (call in calls) {
            assertNull(call.text, IncludePathResolver.resolve(call, source.virtualFile!!))
        }
    }

    fun testRepeatedWildcardQueriesDoNotRescanAnUnchangedDirectory() {
        val source = configureProjectFile("repeat/xmake.lua", "includes(\"child*.lua\")")
        val call = requireNotNull(callNamed(source))
        val match = LightVirtualFile("child-a.lua")
        var listings = 0
        val directory = object : LightVirtualFile("repeat") {
            override fun isDirectory() = true
            override fun getChildren(): Array<VirtualFile> {
                listings++
                return arrayOf(match)
            }
        }
        val caller = object : LightVirtualFile("xmake.lua") {
            override fun getParent(): VirtualFile = directory
        }

        fun matches() = requireNotNull(IncludePathResolver.resolve(call, caller)).single().files
        assertEquals(listOf(match), matches())
        val initialListings = listings
        repeat(5) { assertEquals(listOf(match), matches()) }
        assertEquals(initialListings, listings)
    }

    fun testWildcardIncludesPickUpNewMatchesWithoutEditingTheCaller() {
        val first = myFixture.addFileToProject("pattern/child-a.lua", "return true")
        val source = configureProjectFile("pattern/xmake.lua", "includes(\"child*.lua\")")

        assertEquals(listOf(first.virtualFile), loadsOf(source).single().files)
        val second = myFixture.addFileToProject("pattern/child-b.lua", "return true")
        assertEquals(listOf(first.virtualFile, second.virtualFile), loadsOf(source).single().files)
    }

    fun testRequiresReadAccessAndPropagatesCancellation() {
        myFixture.addFileToProject("thread/child.lua", "return true")
        val source = configureProjectFile("thread/xmake.lua", "includes(\"child.lua\")")
        val call = requireNotNull(callNamed(source))

        val failure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching { IncludePathResolver.resolve(call, source.virtualFile!!) }
                .exceptionOrNull() ?: "no failure"
        }.get(30, TimeUnit.SECONDS)
        assertTrue(failure.toString(), failure is Throwable)

        val indicator = EmptyProgressIndicator().apply { cancel() }
        var canceled = false
        try {
            ProgressManager.getInstance().runProcess(
                Computable {
                    indicator.cancel()
                    IncludePathResolver.resolve(call, source.virtualFile!!)
                },
                indicator,
            )
        } catch (_: ProcessCanceledException) {
            canceled = true
        }
        assertTrue("loading must propagate cancellation", canceled)
    }

    private fun loadsOf(source: PsiFile): List<IncludePathResolver.PathResolution> =
        requireNotNull(IncludePathResolver.resolve(requireNotNull(callNamed(source)), source.virtualFile!!))

    private fun configureProjectFile(path: String, text: String): PsiFile {
        val file = myFixture.addFileToProject(path, text)
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        return myFixture.file
    }

    private fun callNamed(file: PsiFile): LuaFunctionCall? =
        PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            .singleOrNull { it.calleeName in IncludeCall.names }
}
