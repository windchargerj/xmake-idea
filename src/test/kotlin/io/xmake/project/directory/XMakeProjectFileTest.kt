package io.xmake.project.directory

import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import java.io.File

/** What counts as a change of the project's description, given the files xmake reported it
 *  loaded. The events are built, not fired: the predicate reads a file and its event alone. */
class XMakeProjectFileTest : BasePlatformTestCase() {

    private fun file(path: String): VirtualFile =
        requireNotNull(myFixture.addFileToProject(path, "-- $path").virtualFile) { "no file $path" }

    private fun directory(path: String): VirtualFile =
        requireNotNull(myFixture.tempDirFixture.findOrCreateDir(path)) { "no directory $path" }

    private fun saved(file: VirtualFile): VFileContentChangeEvent =
        VFileContentChangeEvent(null, file, file.modificationStamp, file.modificationStamp + 1)

    private fun created(parent: VirtualFile, name: String): VFileCreateEvent =
        VFileCreateEvent(null, parent, name, false, null, null, null)

    private fun createdDirectory(parent: VirtualFile, name: String): VFileCreateEvent =
        VFileCreateEvent(null, parent, name, true, null, null, null)

    private fun renamed(file: VirtualFile, from: String, to: String): VFilePropertyChangeEvent =
        VFilePropertyChangeEvent(null, file, VirtualFile.PROP_NAME, from, to)

    fun testASavedFileXmakeLoadedCountsWhateverItsName() {
        val settings = file("cfg/settings.lua")

        assertTrue(isDescriptionVfsEvent(saved(settings), listOf(settings.path)))
        assertFalse("xmake loaded no such file", isDescriptionVfsEvent(saved(settings), emptyList()))
        assertFalse("another file of the directory is loaded", isDescriptionVfsEvent(saved(settings), listOf(file("cfg/other.lua").path)))
        assertFalse("a longer name only starts like it", isDescriptionVfsEvent(saved(settings), listOf(settings.path + ".bak")))
    }

    /** The root counts whatever xmake answered, and nothing else does before it answered. */
    fun testTheRootCountsBeforeXmakeAnswered() {
        val root = file(XMAKE_LUA_FILE_NAME)
        val helper = file("modules/helper.lua")

        assertTrue(isDescriptionVfsEvent(saved(root), emptyList()))
        assertTrue("a file named xmake.lua that appears anywhere", isDescriptionVfsEvent(created(directory("elsewhere"), XMAKE_LUA_FILE_NAME), emptyList()))
        assertFalse(isDescriptionVfsEvent(saved(helper), emptyList()))
        assertFalse("a .lua file that appears", isDescriptionVfsEvent(created(helper.parent, "new.lua"), emptyList()))
    }

    /** An `includes` whose file was missing starts to load a `.lua` file that appears where
     *  the loaded files are: under the directory of one of them. */
    fun testALuaFileThatAppearsCountsWhereTheLoadedFilesAre() {
        val root = file(XMAKE_LUA_FILE_NAME)
        val settings = file("cfg/settings.lua")

        assertTrue(isDescriptionVfsEvent(created(settings.parent, "new.lua"), listOf(settings.path)))
        assertTrue("a lua file in another case", isDescriptionVfsEvent(created(settings.parent, "NEW.LUA"), listOf(settings.path)))
        assertTrue("under the root", isDescriptionVfsEvent(created(directory("modules"), "new.lua"), listOf(root.path)))
        assertFalse("not under the directory of the loaded file", isDescriptionVfsEvent(created(directory("modules"), "new.lua"), listOf(settings.path)))
        assertFalse("a directory whose name only starts like the one that holds the loaded file",
            isDescriptionVfsEvent(created(directory("cfgx"), "new.lua"), listOf(settings.path)))
        assertFalse("a directory that appears", isDescriptionVfsEvent(createdDirectory(root.parent, "more"), listOf(root.path)))
        assertFalse("a directory whose name ends like a lua file", isDescriptionVfsEvent(createdDirectory(settings.parent, "dir.lua"), listOf(settings.path)))
        assertFalse("a file of another kind", isDescriptionVfsEvent(created(settings.parent, "new.txt"), listOf(settings.path)))
    }

    /** A `.lua` file counts where it comes to and where it leaves: an `includes` may find it
     *  now, or may have loaded it there. */
    fun testALuaFileThatMovesIsRenamedOrGoesCountsOnEitherSide() {
        val settings = file("cfg/settings.lua")
        val other = file("cfg/other.lua")
        val helper = file("modules/helper.lua")
        val loaded = listOf(settings.path)

        assertTrue("to where the loaded files are", isDescriptionVfsEvent(VFileMoveEvent(null, helper, settings.parent), loaded))
        assertTrue("from where the loaded files are", isDescriptionVfsEvent(VFileMoveEvent(null, other, directory("modules")), loaded))
        assertFalse("elsewhere", isDescriptionVfsEvent(VFileMoveEvent(null, helper, directory("src")), loaded))
        assertTrue("it goes", isDescriptionVfsEvent(VFileDeleteEvent(null, other), loaded))
        assertFalse(isDescriptionVfsEvent(VFileDeleteEvent(null, helper), loaded))
        assertTrue("renamed where the loaded files are", isDescriptionVfsEvent(renamed(other, "other.lua", "another.lua"), loaded))
        assertTrue("it comes to be a file an includes may load", isDescriptionVfsEvent(renamed(file("cfg/notes.txt"), "notes.txt", "notes.lua"), loaded))
        assertTrue("it stops being one", isDescriptionVfsEvent(renamed(settings, "settings.lua", "settings.txt"), loaded))
        assertFalse("renamed elsewhere", isDescriptionVfsEvent(renamed(helper, "helper.lua", "another.lua"), loaded))
    }

    /** The includes of a description name a path, so a directory counts by what is in it: an
     *  xmake.lua that a directory `includes` comes to find, or a file an `includes` loaded
     *  that leaves with it. */
    fun testADirectoryCountsByTheLuaFilesInIt() {
        val loaded = listOf(file(XMAKE_LUA_FILE_NAME).path)
        val cfg = directory("cfg")
        file("cfg/settings.lua")
        val deep = directory("deep")
        file("deep/inner/helper.lua")
        val docs = directory("docs")
        file("docs/readme.txt")

        assertTrue(isDescriptionVfsEvent(renamed(cfg, "cfg", "conf"), loaded))
        assertTrue("the lua file lies deeper", isDescriptionVfsEvent(renamed(deep, "deep", "deeper"), loaded))
        assertTrue(isDescriptionVfsEvent(VFileMoveEvent(null, cfg, directory("src")), loaded))
        assertFalse("nothing xmake may load is in it", isDescriptionVfsEvent(renamed(docs, "docs", "doc"), loaded))
        assertFalse("before xmake answered", isDescriptionVfsEvent(renamed(cfg, "cfg", "conf"), emptyList()))
        assertFalse("only another property of the directory changed, one whose values are paths",
            isDescriptionVfsEvent(VFilePropertyChangeEvent(null, cfg, VirtualFile.PROP_SYMLINK_TARGET, "/old/target", "/new/target"), loaded))
    }

    /** A deleted directory gets the only event, and cannot be read once it is applied: it
     *  counts when a file xmake loaded lay under it, and its other files do not matter. */
    fun testADirectoryThatGoesCountsWhenALoadedFileLayUnderIt() {
        val loaded = listOf(file(XMAKE_LUA_FILE_NAME).path, file("cfg/settings.lua").path)
        val cfg = directory("cfg")
        file("docs/readme.txt")

        assertTrue(isDescriptionVfsEvent(VFileDeleteEvent(null, cfg), loaded))
        assertFalse("nothing xmake loaded lay under it", isDescriptionVfsEvent(VFileDeleteEvent(null, directory("docs")), loaded))
        assertFalse("before xmake answered", isDescriptionVfsEvent(VFileDeleteEvent(null, cfg), emptyList()))
    }

    /** A description may load a file from outside the directory of its root, with `..`: a
     *  directory such a file lies under counts when it moves or goes. */
    fun testADirectoryCountsWhenALoadedFileLiesUnderIt() {
        val loaded = listOf(file("lib/sub/cfg.lua").path)
        val lib = directory("lib")

        assertTrue(isDescriptionVfsEvent(renamed(lib, "lib", "libs"), loaded))
        assertTrue(isDescriptionVfsEvent(VFileMoveEvent(null, lib, directory("vendor")), loaded))
        assertTrue(isDescriptionVfsEvent(VFileDeleteEvent(null, lib), loaded))
    }

    fun testAFileOfAnotherKindDoesNotCount() {
        val loaded = listOf(file(XMAKE_LUA_FILE_NAME).path)
        val notes = file("docs/notes.txt")

        assertFalse(isDescriptionVfsEvent(saved(notes), loaded))
        assertFalse(isDescriptionVfsEvent(created(notes.parent, "new.txt"), loaded))
        assertFalse(isDescriptionVfsEvent(VFileDeleteEvent(null, notes), loaded))
        assertFalse(isDescriptionVfsEvent(VFileMoveEvent(null, notes, directory("src")), loaded))
        assertFalse(isDescriptionVfsEvent(renamed(notes, "notes.txt", "readme.txt"), loaded))
    }

    /** A loaded file that lies in no directory tells nothing about where the files are; the
     *  others still do. */
    fun testALoadedFileWithoutADirectoryDoesNotHideTheOthers() {
        val settings = file("cfg/settings.lua")

        assertTrue(isDescriptionVfsEvent(created(settings.parent, "new.lua"), listOf("elsewhere.lua", settings.path)))
        assertFalse(isDescriptionVfsEvent(created(directory("modules"), "new.lua"), listOf("elsewhere.lua", settings.path)))
    }

    fun testPathsAreToldApartAsTheFileSystemTellsThem() {
        val settings = file("cfg/settings.lua")
        val saved = saved(settings)
        val appearing = created(settings.parent, "new.lua")

        assertTrue("the spelling of the host", isDescriptionVfsEvent(saved, listOf(settings.path.replace('/', File.separatorChar))))
        assertTrue("the spelling of the host", isDescriptionVfsEvent(appearing, listOf(settings.path.replace('/', File.separatorChar))))
        assertEquals(
            "the case, as the file system tells files apart by",
            !settings.fileSystem.isCaseSensitive,
            isDescriptionVfsEvent(saved, listOf(settings.path.uppercase())),
        )
        assertEquals(
            "the case, as the file system tells files apart by",
            !settings.fileSystem.isCaseSensitive,
            isDescriptionVfsEvent(appearing, listOf(settings.path.uppercase())),
        )
    }
}
