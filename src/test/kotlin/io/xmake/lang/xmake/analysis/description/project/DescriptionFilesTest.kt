package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier

class DescriptionFilesTest : XMakeTestCase() {
    fun testAssignmentsInsideFunctionsAreNotGlobalsOfTheDescription() {
        val file = myFixture.addFileToProject(
            "xmake.lua",
            """
            visible = 1
            function named() named_body_only = 1 end
            local function helper() local_body_only = 1 end
            local anonymous = function() anonymous_body_only = 1 end
            """.trimIndent(),
        )

        val globals = DescriptionFiles.of(file).single().topLevelGlobals.keys
        assertEquals(setOf("visible", "named"), globals)
    }

    fun testSameFileWritesJoinTheTimelineOnlyAfterTheStatement() {
        val root = myFixture.addFileToProject(
            "xmake.lua",
            """
            helper = 1
            local seen = helper
            """.trimIndent(),
        )
        val reference = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java).last { it.text == "helper" }

        val write = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java).first { it.text == "helper" }
        assertNull(DescriptionFiles.globalSourceBefore(write, "helper"))
        assertTrue(DescriptionFiles.globalDeclarationsBefore(write).isEmpty())
        assertEquals(root.virtualFile, DescriptionFiles.globalSourceBefore(reference, "helper")?.virtualFile)
        assertSame(write, DescriptionFiles.globalDeclarationBefore(reference, "helper"))
        assertEquals(listOf(write), DescriptionFiles.globalDeclarationsBefore(reference))
    }

    fun testGlobalBeforeAnIncludeStaysVisibleToTheIncludedFile() {
        val root = myFixture.addFileToProject(
            "xmake.lua",
            """
            function helper() return 1 end
            includes("sub")
            function helper() return 2 end
            """.trimIndent(),
        )
        val sub = myFixture.addFileToProject("sub/xmake.lua", "local value = helper()")
        val reference = PsiTreeUtil.findChildrenOfType(sub, LuaIdentifier::class.java).single { it.text == "helper" }
        val firstDeclaration = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java)
            .filter { it.text == "helper" }
            .minBy { it.textOffset }

        assertNotNull(DescriptionFiles.globalSourceBefore(reference, "helper"))
        val declaration = DescriptionFiles.globalDeclarationBefore(reference, "helper")
        assertNotNull(declaration)
        assertEquals(firstDeclaration.textOffset, declaration?.textOffset)
        assertTrue(declaration!!.textOffset < root.text.indexOf("includes(\"sub\")"))
    }

    fun testGlobalRedeclaredAfterAnIncludeIsWhatALaterIncludedFileSees() {
        myFixture.addFileToProject("first/xmake.lua", "function helper() return 1 end")
        val last = myFixture.addFileToProject("last/xmake.lua", "local value = helper()")
        val root = myFixture.addFileToProject(
            "xmake.lua",
            """
            includes("first")
            function helper() return 2 end
            includes("last")
            """.trimIndent(),
        )
        val reference = PsiTreeUtil.findChildrenOfType(last, LuaIdentifier::class.java).single { it.text == "helper" }
        val secondDeclaration = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java)
            .filter { it.text == "helper" }
            .maxBy { it.textOffset }

        val declaration = DescriptionFiles.globalDeclarationBefore(reference, "helper")
        assertNotNull(declaration)
        assertEquals(secondDeclaration.textOffset, declaration?.textOffset)
        assertTrue(declaration!!.textOffset > root.text.indexOf("includes(\"first\")"))
    }

    /** A place in a file included twice belongs to both occurrences. A declaration reached only
     *  by the second occurrence must not become visible at the first occurrence. */
    fun testALaterGlobalFromARepeatedIncludeDoesNotLeakIntoAnEarlierOccurrence() {
        val sub = myFixture.addFileToProject("repeat/sub/xmake.lua", "local seen = late")
        val root = myFixture.addFileToProject(
            "xmake.lua",
            """
            includes("repeat/sub")
            late = 1
            includes("repeat/sub")
            """.trimIndent(),
        )
        val references = PsiTreeUtil.findChildrenOfType(sub, LuaIdentifier::class.java).filter { it.text == "late" }
        assertTrue("late identifiers=${references.map { it.textOffset }}", references.isNotEmpty())
        val reference = references.single()

        assertNull(DescriptionFiles.globalDeclarationBefore(reference, "late"))
        assertFalse(
            DescriptionFiles.globalDeclarationsBefore(reference)
                .any { it.text == "late" },
        )
        assertTrue(root.text.indexOf("late = 1") > 0)
    }

    fun testIncludesInsideACalledFunctionLoadsItsFile() {
        myFixture.addFileToProject("deps/xmake.lua", "target(\"from_deps\") target_end()")
        val file = configureXMakeLua(
            """
            local function load() includes("deps") end
            load()
            """.trimIndent(),
        )

        assertEquals(listOf("from_deps"), XMakeDeclarations.shortNames(file, "target"))
    }

    fun testIncludesInsideAConfigurationFunctionLoadsItsFile() {
        myFixture.addFileToProject("deps/xmake.lua", "target(\"from_deps\") target_end()")
        val file = configureXMakeLua(
            """
            target("demo", function () includes("deps") end)
            """.trimIndent(),
        )

        assertEquals(listOf("demo", "from_deps"), XMakeDeclarations.shortNames(file, "target"))
    }

    /** The description is one root-owned model: an included file reuses the root's build instead
     *  of producing another copy on its own PSI. */
    fun testAnIncludedFileReusesTheRootDescription() {
        val root = myFixture.addFileToProject(
            "xmake.lua",
            """
            includes("shared/sub.lua")
            """.trimIndent(),
        )
        val sub = myFixture.addFileToProject("shared/sub.lua", "target('from_sub') target_end()")

        val fromRoot = requireNotNull(DescriptionFiles.executionTrace(root))
        val fromSub = requireNotNull(DescriptionFiles.executionTrace(sub))

        assertSame(fromRoot, fromSub)
        assertSame(ProjectDeclarationIndex.forPlace(root), ProjectDeclarationIndex.forPlace(sub))
        assertEquals(2, fromSub.files.size)
    }

    fun testNewIncludesInvalidateTheSharedTraceAndDeclarationIndexTogether() {
        val root = myFixture.addFileToProject("xmake.lua", "includes('sub')")
        val before = ProjectDeclarationIndex.forPlace(root)
        assertTrue(before.declarationSites.isEmpty())
        val sub = myFixture.addFileToProject("sub/xmake.lua", "target('added')")
        val after = ProjectDeclarationIndex.forPlace(sub)
        assertNotSame(before, after)
        assertSame(after, ProjectDeclarationIndex.forPlace(root))
        assertEquals("added", after.declarationSites.single().key.name)
        assertSame(requireNotNull(DescriptionFiles.executionTrace(root)).loads.last(), after.declarationSites.single().load)
    }

    fun testModuleSearchUsesLoadOrderAndIgnoresScriptAndUnreachableAdditions() {
        fun directory(name: String) = myFixture.addFileToProject("$name/module.lua", "").virtualFile.parent
        val first = directory("first")
        val middle = directory("middle")
        val included = directory("sub/vendor")
        val last = directory("last")
        directory("script")
        directory("skipped")
        myFixture.addFileToProject("sub/xmake.lua", "add_moduledirs('vendor')")
        val root = configureXMakeLua(
            """
            add_moduledirs("first")
            includes("sub")
            add_moduledirs("middle")
            includes("sub")
            add_moduledirs("last")
            if false then add_moduledirs("skipped") end
            target("demo", function()
                on_load(function() add_moduledirs("script") end)
            end)
            """.trimIndent(),
        )
        assertEquals(listOf(last, included, middle, first), DescriptionFiles.moduleDirectories(root))
    }
}
