package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.identifiers.ReferenceTarget

class DescriptionFilesTest : XMakeTestCase() {
    fun testUncalledFunctionsDoNotPublishTheirBodyWrites() {
        val file = myFixture.addFileToProject(
            "xmake.lua",
            """
            visible = 1
            function named() named_body_only = 1 end
            local function helper() local_body_only = 1 end
            local anonymous = function() anonymous_body_only = 1 end
            """.trimIndent(),
        )

        val model = requireNotNull(DescriptionModel.forPlace(file))
        val writes = model.globalWritesBefore(file.virtualFile, file.textLength)
        assertEquals(listOf("named", "visible"), writes.map { it.name }.toList())
    }

    fun testSameFileWritesJoinTheTimelineOnlyAfterTheStatement() {
        val root = myFixture.addFileToProject(
            "xmake.lua",
            """
            helper = 1
            local seen = helper
            """.trimIndent(),
        )
        val (write, reference) = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java)
            .filter { it.text == "helper" }

        assertTrue(DescriptionGlobals.writesBefore(write, write.textOffset).none())
        assertEquals(listOf(write), DescriptionGlobals.writesBefore(reference, reference.textOffset).toList())
        assertEquals(ReferenceTarget.Declaration(write), IdentifierReferenceQuery.resolve(reference))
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
        val firstDeclaration = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java).first { it.text == "helper" }

        assertEquals(ReferenceTarget.Declaration(firstDeclaration), IdentifierReferenceQuery.resolve(reference))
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
        val redeclaration = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java).single { it.text == "helper" }

        assertEquals(ReferenceTarget.Declaration(redeclaration), IdentifierReferenceQuery.resolve(reference))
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
        val reference = PsiTreeUtil.findChildrenOfType(sub, LuaIdentifier::class.java).single { it.text == "late" }
        val model = requireNotNull(DescriptionModel.forPlace(root))

        assertEquals(listOf(root, sub, sub), model.loads.map { it.source.psi })
        assertNull(IdentifierReferenceQuery.resolve(reference))
        assertTrue(DescriptionGlobals.writesBefore(reference, reference.textOffset).none())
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

    fun testUnloadedFileSeesItsOwnWritesBeforeProjectGlobals() {
        val root = myFixture.addFileToProject("xmake.lua", "shared = 1")
        val other = myFixture.addFileToProject("other/xmake.lua", "shared = 2\nlocal seen = shared")
        val (write, reference) = PsiTreeUtil.findChildrenOfType(other, LuaIdentifier::class.java)
            .filter { it.text == "shared" }
        val model = requireNotNull(DescriptionModel.forPlace(other))

        assertEquals(root.virtualFile, model.files.single().virtualFile)
        assertEquals(ReferenceTarget.Declaration(write), IdentifierReferenceQuery.resolve(reference))
        assertEquals(
            listOf(other, root),
            DescriptionGlobals.writesBefore(reference, reference.textOffset).map { it.containingFile }.toList(),
        )
    }

    fun testRootAndIncludedLuaFileSeeEachOthersTargets() {
        val root = myFixture.addFileToProject(
            "xmake.lua",
            """
            target("app")
            target_end()
            includes("shared/sub.lua")
            """.trimIndent(),
        )
        val sub = myFixture.addFileToProject("shared/sub.lua", "target('from_sub') target_end()")

        for (file in listOf(root, sub)) {
            assertEquals(listOf("app", "from_sub"), XMakeDeclarations.shortNames(file, "target"))
            assertEquals(
                mapOf("app" to root.virtualFile, "from_sub" to sub.virtualFile),
                XMakeDeclarations.declarationSites(file).associate { it.key.name to it.source },
            )
        }
    }

    fun testCreatingAMissingIncludeMakesItsGlobalsAndTargetsVisibleTogether() {
        val root = myFixture.addFileToProject("xmake.lua", "includes('sub')\nlocal seen = shared")
        val reference = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java).single { it.text == "shared" }
        assertNull(IdentifierReferenceQuery.resolve(reference))
        assertTrue(XMakeDeclarations.declarationSites(root).isEmpty())

        val sub = myFixture.addFileToProject("sub/xmake.lua", "shared = 1\ntarget('added')")
        val write = PsiTreeUtil.findChildrenOfType(sub, LuaIdentifier::class.java).single { it.text == "shared" }
        for (file in listOf(sub, root)) {
            val site = XMakeDeclarations.declarationSites(file).single()
            assertEquals(XMakeDeclarations.DeclarationKey("target", emptyList(), "added"), site.key)
            assertEquals(sub.virtualFile, site.source)
        }
        assertEquals(ReferenceTarget.Declaration(write), IdentifierReferenceQuery.resolve(reference))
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
        val model = requireNotNull(DescriptionModel.forPlace(root))
        assertEquals(listOf(last, included, middle, first), model.moduleDirectories)
    }
}
