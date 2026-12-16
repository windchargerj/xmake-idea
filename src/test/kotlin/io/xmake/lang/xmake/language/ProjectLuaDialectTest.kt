package io.xmake.lang.xmake.language

import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.runReadActionBlocking
import com.intellij.openapi.application.runWriteAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.util.xmlb.XmlSerializer
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.lua.dialect.LuaSyntax
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeEngineListener
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeEngineCapabilitiesFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeEnvironment

/** Syntax selection, persistence and reparsing of project and external files. */
class ProjectLuaDialectTest : XMakeTestCase() {

    fun testUntilXmakeReportsTheProjectParsesAsLua55() {
        val dialect = project.luaDialect

        assertEquals(LuaDialect.LUA_5_5.syntax, dialect.syntax())
        assertEquals("In use: Lua 5.5, until the project's xmake reports its engine", dialect.inUse())
    }

    fun testTheEngineXmakeReportsDecides() {
        report(engine = engine(integerDivision = true, bitwise = true, attributes = true), xmakeVersion = "3.0.8")

        val dialect = project.luaDialect
        assertEquals(LuaDialect.LUA_5_4.syntax, dialect.syntax())
        assertEquals("In use: Lua 5.4, reported by xmake 3.0.8", dialect.inUse())
    }

    fun testAFixedDialectWinsOverTheReport() {
        project.luaDialect.loadState(ProjectLuaDialect.State(luaDialect = LuaDialect.LUA_5_3))
        report(engine = engine(integerDivision = true, bitwise = true, attributes = true), xmakeVersion = "3.0.8")

        val dialect = project.luaDialect
        assertEquals(LuaDialect.LUA_5_3.syntax, dialect.syntax())
        assertEquals("In use: Lua 5.3, fixed here; xmake 3.0.8 reports Lua 5.4", dialect.inUse())
    }

    fun testAFixedDialectIsInUseWhileNothingReports() {
        project.luaDialect.loadState(ProjectLuaDialect.State(luaDialect = LuaDialect.LUAJIT))

        val dialect = project.luaDialect
        assertEquals(LuaDialect.LUAJIT.syntax, dialect.syntax())
        assertEquals("In use: LuaJIT, fixed here", dialect.inUse())
    }

    fun testAReportMatchingNoLuaVersionIsFollowedAsAnswered() {
        report(engine = engine(bitwise = true), xmakeVersion = "2.5.7")

        val dialect = project.luaDialect
        assertEquals(LuaSyntax(gotoAndLabels = true, bitwise = true), dialect.syntax())
        assertEquals("In use: LuaJIT, reported by xmake 2.5.7", dialect.inUse())
    }

    fun testAnEngineThatReservesGlobalIsFollowed() {
        report(
            engine = engine(
                integerDivision = true,
                bitwise = true,
                attributes = true,
                globalDeclarations = true,
                globalAsName = false,
            ),
            xmakeVersion = "3.1.2",
        )

        val syntax = project.luaDialect.syntax()
        assertEquals(true, syntax.globalDeclarations)
        assertEquals(false, syntax.globalIsName)
    }

    /** The stored form carries the dialect by its name, and reads the whole state back. */
    fun testTheStateSurvivesItsStoredForm() {
        val state = ProjectLuaDialect.State(luaDialect = LuaDialect.LUA_5_4)

        val stored = XmlSerializer.serialize(state)
        val option = stored.getChildren("option").single { it.getAttributeValue("name") == "luaDialect" }
        assertEquals("LUA_5_4", option.getAttributeValue("value"))
        assertEquals(state, XmlSerializer.deserialize(stored, ProjectLuaDialect.State::class.java))
    }

    /** Following xmake is stored as an option without a value, and reads back as following. */
    fun testFollowingXmakeSurvivesItsStoredForm() {
        val stored = XmlSerializer.serialize(ProjectLuaDialect.State())

        val option = stored.getChildren("option").single { it.getAttributeValue("name") == "luaDialect" }
        assertNull(option.getAttributeValue("value"))
        assertEquals(ProjectLuaDialect.State(), XmlSerializer.deserialize(stored, ProjectLuaDialect.State::class.java))
    }

    /** Files parsed by one dialect parse again once another one is in use. */
    fun testFilesParseAgainOnceAnotherDialectIsInUse() {
        val file = configureXMakeLua("local x <const> = 1")
        val virtualFile = file.virtualFile
        assertTrue(errorsIn(file).isEmpty())

        project.luaDialect.fix(LuaDialect.LUAJIT)
        awaitUntil { errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))).isNotEmpty() }

        val parsedAgain = requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))
        assertTrue(errorsIn(parsedAgain).isNotEmpty())
    }

    /** A file of the project that no editor shows parses again too, and its text stays. */
    fun testAFileNoEditorShowsParsesAgainWithItsTextIntact() {
        val directory = myFixture.tempDirFixture.findOrCreateDir("probe")
        val virtualFile = runWriteAction {
            directory.createChildData(this, "xmake.lua").also { VfsUtil.saveText(it, "local y <close> = nil") }
        }
        val file = requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))
        assertTrue(errorsIn(file).isEmpty())

        project.luaDialect.fix(LuaDialect.LUAJIT)
        awaitUntil { errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))).isNotEmpty() }

        val parsedAgain = requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))
        assertTrue(errorsIn(parsedAgain).isNotEmpty())
        assertEquals("local y <close> = nil", parsedAgain.text)
    }

    fun testAFileNamedInAnotherCaseParsesAgainWithItsTextIntact() {
        val directory = myFixture.tempDirFixture.findOrCreateDir("probe")
        val virtualFile = runWriteAction {
            directory.createChildData(this, "XMAKE.LUA").also { VfsUtil.saveText(it, "local y <close> = nil") }
        }
        assertTrue(errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))).isEmpty())

        project.luaDialect.fix(LuaDialect.LUAJIT)
        awaitUntil { errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))).isNotEmpty() }

        val parsedAgain = requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))
        assertTrue(errorsIn(parsedAgain).isNotEmpty())
        assertEquals("local y <close> = nil", parsedAgain.text)
    }

    /** A file from outside the project that an editor shows parses again too. */
    fun testAnOpenFileFromOutsideTheProjectParsesAgain() {
        val outside = temporaryDirectory("outside").resolve("xmake.lua").also { it.writeText("local x <const> = 1") }
        val openFile = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(outside))
        myFixture.openFileInEditor(openFile)
        try {
            assertTrue(openFile in FileEditorManager.getInstance(project).openFiles)
            assertTrue(errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(openFile))).isEmpty())

            project.luaDialect.fix(LuaDialect.LUAJIT)
            awaitUntil { errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(openFile))).isNotEmpty() }

            val parsedAgain = requireNotNull(PsiManager.getInstance(project).findFile(openFile))
            assertTrue(errorsIn(parsedAgain).isNotEmpty())
        } finally {
            FileEditorManager.getInstance(project).closeFile(openFile)
        }
    }

    fun testFilesParseWithTheLatestDialectOnceIndexesAreReady() {
        val file = configureXMakeLua("local x <const> = 1")
        val virtualFile = file.virtualFile
        val manager = PsiManager.getInstance(project)
        val dialect = project.luaDialect
        assertTrue(errorsIn(file).isEmpty())

        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            assertTrue(DumbService.getInstance(project).isDumb)
            dialect.fix(LuaDialect.LUA_5_4)
            dialect.fix(LuaDialect.LUAJIT)
            runReadActionBlocking {
                assertSame(file, manager.findFile(virtualFile))
                assertTrue(errorsIn(file).isEmpty())
            }
        }

        awaitUntil { errorsIn(requireNotNull(manager.findFile(virtualFile))).isNotEmpty() }
        assertTrue(errorsIn(requireNotNull(manager.findFile(virtualFile))).isNotEmpty())
    }

    fun testEngineChangeDoesNotInvalidateAFixedDialect() {
        val dialect = project.luaDialect
        dialect.fix(LuaDialect.LUA_5_5)
        val before = dialect.modificationCount
        report(engine = engine(), xmakeVersion = "2.5.7")

        project.service<XMakeEngineListener>().luaEngineChanged()

        assertEquals(before, dialect.modificationCount)
        assertEquals(LuaDialect.LUA_5_5.syntax, dialect.syntax())
    }

    fun testTheCatalogsPortReachesTheProjectsLuaDialect() {
        val file = configureXMakeLua("local x <const> = 1")
        report(engine = engine(), xmakeVersion = "2.5.7")

        project.service<XMakeEngineListener>().luaEngineChanged()
        awaitUntil { errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(file.virtualFile))).isNotEmpty() }

        assertTrue(errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(file.virtualFile))).isNotEmpty())
    }

    fun testTheEditorShowsTheErrorsOfTheDialectInUse() {
        val file = configureXMakeLua("local x <const> = 1")
        assertTrue(myFixture.doHighlighting().none { it.severity == HighlightSeverity.ERROR })

        project.luaDialect.fix(LuaDialect.LUAJIT)
        // Wait for reparsing before starting the next highlighting pass.
        awaitUntil { errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(file.virtualFile))).isNotEmpty() }

        assertTrue(myFixture.doHighlighting().any { it.severity == HighlightSeverity.ERROR })
    }

    fun testFilesStayWhileTheDialectInUseDoesNotChange() {
        val file = configureXMakeLua("local x <const> = 1")

        val before = project.luaDialect.modificationCount
        project.luaDialect.fix(LuaDialect.LUA_5_5)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertEquals(before, project.luaDialect.modificationCount)

        assertSame(file, PsiManager.getInstance(project).findFile(file.virtualFile))
    }

    private fun errorsIn(file: PsiFile): Collection<PsiErrorElement> =
        PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)

    private fun awaitUntil(condition: () -> Boolean) {
        PlatformTestUtil.waitWithEventsDispatching("Lua dialect reparse", { condition() }, 10)
    }

    private fun engine(
        integerDivision: Boolean = false,
        bitwise: Boolean = false,
        attributes: Boolean = false,
        globalDeclarations: Boolean = false,
        globalAsName: Boolean = true,
    ): XMakeEngineCapabilitiesFact = XMakeEngineCapabilitiesFact(
        integerDivision = integerDivision,
        bitwise = bitwise,
        gotoAndLabels = true,
        attributes = attributes,
        globalDeclarations = globalDeclarations,
        namedVararg = globalDeclarations,
        globalAsName = globalAsName,
    )

    private fun report(engine: XMakeEngineCapabilitiesFact, xmakeVersion: String) {
        val catalog = XMakeApiCatalog.from(
            XMakeRuntimeApiFacts(
                environment = XMakeRuntimeEnvironment(xmakeVersion = xmakeVersion, engine = engine),
            ),
        )
        val source = project.service<XMakeCatalogSource>()
        require(source is FakeXMakeCatalogSource) { "the test base installs the fake source" }
        source.publishApi(catalog)
    }
}
