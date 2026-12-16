package io.xmake.lang.xmake.language

import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.runWriteAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.DumbModeTask
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The Lua syntax a project's files are parsed with: the dialect its settings fix, else the one
 *  its xmake reports, else Lua 5.5 until it reports. */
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

    /** An engine that adds up to no Lua version is followed as it answered. */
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

    /** A file of the project named `xmake.lua` in another case is of the type too, so it parses
     *  again like any other. */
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
        FileEditorManager.getInstance(project).openFile(openFile, false)
        try {
            assertTrue(errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(openFile))).isEmpty())

            project.luaDialect.fix(LuaDialect.LUAJIT)
            awaitUntil { errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(openFile))).isNotEmpty() }

            val parsedAgain = requireNotNull(PsiManager.getInstance(project).findFile(openFile))
            assertTrue(errorsIn(parsedAgain).isNotEmpty())
        } finally {
            FileEditorManager.getInstance(project).closeFile(openFile)
        }
    }

    /** While the indexes update, which finding the project's files by name needs, they wait and
     *  parse again once the updates are over. */
    fun testFilesParseAgainOnceTheIndexesAreBack() {
        val file = configureXMakeLua("local x <const> = 1")
        val updating = CountDownLatch(1)
        object : DumbModeTask() {
            override fun performInDumbMode(indicator: ProgressIndicator) {
                updating.await(30, TimeUnit.SECONDS)
            }
        }.queue(project)
        try {
            awaitUntil { DumbService.getInstance(project).isDumb }
            project.luaDialect.fix(LuaDialect.LUAJIT)
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

            assertSame(file, PsiManager.getInstance(project).findFile(file.virtualFile))
        } finally {
            updating.countDown()
        }
        awaitUntil { !DumbService.getInstance(project).isDumb }
        awaitUntil { errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(file.virtualFile))).isNotEmpty() }

        assertTrue(errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(file.virtualFile))).isNotEmpty())
    }

    /** The descriptor registers a relay under the catalog's port; a word through it parses the
     *  files again. */
    fun testTheCatalogsPortReachesTheProjectsLuaDialect() {
        val file = configureXMakeLua("local x <const> = 1")
        report(engine = engine(), xmakeVersion = "2.5.7")

        project.service<XMakeEngineListener>().luaEngineChanged()
        awaitUntil { errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(file.virtualFile))).isNotEmpty() }

        assertTrue(errorsIn(requireNotNull(PsiManager.getInstance(project).findFile(file.virtualFile))).isNotEmpty())
    }

    /** What the editor shows follows: the errors of the dialect in use appear without a touch. */
    fun testTheEditorShowsTheErrorsOfTheDialectInUse() {
        val file = configureXMakeLua("local x <const> = 1")
        assertTrue(myFixture.doHighlighting().none { it.severity == HighlightSeverity.ERROR })

        project.luaDialect.fix(LuaDialect.LUAJIT)
        // The reparse comes as a queued event, and the fixture's highlighting runs queued
        //  events while refusing a change of the model: the wait reads the file, not the editor.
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

    /** Pumps the event queue until [condition] holds, giving up after ten seconds. */
    private fun awaitUntil(condition: () -> Boolean) {
        val giveUpAt = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < giveUpAt) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        assertTrue(condition())
    }

    /** What an engine answered, with the answers a xmake engine of today gives by default. */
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

    /** xmake answers with this engine; it names no API. */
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
