package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Computable
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.modules.ModuleSearchFilesystemPaths
import java.io.File
import java.util.concurrent.TimeUnit

class DescriptionIncludesLoadsTest : XMakeTestCase() {

    /** xmake evaluates every argument and loads what it gets, warning on a path no file matches
     *  and going on (`core/base/interpreter.lua`, `api_builtin_includes`). One argument the IDE
     *  cannot expand therefore hides only itself. */
    fun testAnArgumentThatNamesNothingHidesOnlyItself() {
        val first = myFixture.addFileToProject("mixed/first.lua", "return true").virtualFile
        val later = myFixture.addFileToProject("mixed/later.lua", "return true").virtualFile
        val source = configureProjectFile(
            "mixed/xmake.lua",
            "includes(\"first.lua\", dynamic, \"later.lua\")",
        )

        val loads = loadsOf(source)

        assertEquals(listOf(0, 2), loads.map { it.argumentOrdinal })
        assertEquals(listOf("first.lua", "later.lua"), loads.map { it.requestedSubpath })
        assertEquals(listOf(listOf(first.path), listOf(later.path)), loads.map { it.files.map { f -> f.path } })
    }

    fun testATableArgumentLoadsEachPositionalItem() {
        val first = myFixture.addFileToProject("lists/first.lua", "return true").virtualFile
        val second = myFixture.addFileToProject("lists/second.lua", "return true").virtualFile
        val source = configureProjectFile("lists/xmake.lua", "includes({\"first.lua\", \"second.lua\"})")

        val loads = loadsOf(source)

        assertEquals(listOf(0, 0), loads.map { it.argumentOrdinal })
        assertEquals(listOf("first.lua", "second.lua"), loads.map { it.requestedSubpath })
        assertEquals(first.path, loads[0].files.single().path)
        assertEquals(second.path, loads[1].files.single().path)
    }

    fun testADirectorySubpathLoadsItsProjectFile() {
        val nested = myFixture.addFileToProject("dirs/nested/xmake.lua", "target('nested')").virtualFile
        val source = configureProjectFile("dirs/xmake.lua", "includes(\"nested\")")

        val loads = loadsOf(source)

        assertEquals(listOf("nested"), loads.map { it.requestedSubpath })
        assertEquals(listOf(nested.path), loads.single().files.map { it.path })
    }

    fun testAMissingSubpathNamesNoLoadAndTheOthersStay() {
        myFixture.addFileToProject("missing/first.lua", "return true")
        val source = configureProjectFile(
            "missing/xmake.lua",
            "includes(\"missing.lua\", \"first.lua\")",
        )

        val loads = loadsOf(source)

        assertEquals(listOf("first.lua"), loads.map { it.requestedSubpath })
        assertEquals(listOf(1), loads.map { it.argumentOrdinal })
    }

    fun testAPatternReachingItsOwnFileLeavesThatFileOut() {
        val source = configureProjectFile("self/xmake.lua", "includes(\"*.lua\")")

        assertTrue(loadsOf(source).isEmpty())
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

        assertEquals(listOf(0, 1), loads.map { it.argumentOrdinal })
        assertEquals(listOf("plugins", "more"), loads.map { it.requestedSubpath })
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

        assertNull(loadsOfOrNull(source))
    }

    fun testRequiresReadAccessAndPropagatesCancellation() {
        myFixture.addFileToProject("thread/child.lua", "return true")
        val source = configureProjectFile("thread/xmake.lua", "includes(\"child.lua\")")
        val call = requireNotNull(callNamed(source))

        val failure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching { DescriptionIncludesLoads.of(call, source.virtualFile!!) }
                .exceptionOrNull() ?: "no failure"
        }.get(30, TimeUnit.SECONDS)
        assertTrue(failure.toString(), failure is Throwable)

        val indicator = EmptyProgressIndicator().apply { cancel() }
        var canceled = false
        try {
            ProgressManager.getInstance().runProcess(
                Computable {
                    indicator.cancel()
                    DescriptionIncludesLoads.of(call, source.virtualFile!!)
                },
                indicator,
            )
        } catch (_: ProcessCanceledException) {
            canceled = true
        }
        assertTrue("loading must propagate cancellation", canceled)
    }

    private fun loadsOf(source: PsiFile): List<DescriptionIncludesLoads.Load> =
        requireNotNull(loadsOfOrNull(source))

    private fun loadsOfOrNull(source: PsiFile): List<DescriptionIncludesLoads.Load>? =
        callNamed(source)?.let { DescriptionIncludesLoads.of(it, source.virtualFile!!) }

    private fun configureProjectFile(path: String, text: String): PsiFile {
        val file = myFixture.addFileToProject(path, text)
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        return myFixture.file
    }

    private fun callNamed(file: PsiFile): LuaFunctionCall? =
        PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).toList()
            .filter { it.calleeName in DESCRIPTION_INCLUDE_CALL_NAMES }.singleOrNull()
}
