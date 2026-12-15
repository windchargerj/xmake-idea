package io.xmake.project.directory

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import java.io.File

private const val LUA_FILE_SUFFIX = ".lua"

/** Whether the IDE project root itself contains a root xmake.lua. */
internal val Project.hasRootXMakeLua: Boolean
    get() = basePath?.let(::hasRootXMakeLua) == true

/** Checks a local directory for the root XMake project file. */
internal fun hasRootXMakeLua(directory: String): Boolean =
    File(directory, XMAKE_LUA_FILE_NAME).isFile

/** Whether [event] creates, deletes, moves, or renames an xmake.lua file. Deliberately
 *  over-inclusive: an xmake.lua outside the IDE project may back a configured local
 *  directory, so filtering by project membership would miss relevant changes. */
internal fun isXMakeLuaVfsEvent(event: VFileEvent): Boolean =
    when (event) {
        is VFileCreateEvent, is VFileDeleteEvent, is VFileMoveEvent ->
            event.file?.name?.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true) == true

        is VFilePropertyChangeEvent ->
            event.propertyName == VirtualFile.PROP_NAME &&
                    listOf(event.oldValue, event.newValue).any { value ->
                        value is String && value.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true)
                    }

        else -> false
    }

/** Whether [event] saves the content of an xmake.lua file: no change of existence, but one
 *  for consumers that cache parsed xmake.lua results. */
internal fun isXMakeLuaContentChangeEvent(event: VFileEvent): Boolean =
    event is VFileContentChangeEvent && event.file.name.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true)

/** The files xmake reported it loaded as the project's description in its last successful
 *  answer, as this machine spells them: empty until it answered. */
internal val Project.loadedDescriptionFiles: List<String>
    get() = (service<XMakeCatalogSource>().apiCatalog() as? CatalogSnapshot.Ready)
        ?.value?.environment?.descriptionFiles.orEmpty()

/** Whether [event] may change what xmake loads as the project's description, knowing the
 *  files it reported it loaded ([loaded], as this machine spells them).
 *
 *  A file named xmake.lua always counts ([isXMakeLuaVfsEvent]): it is the root, and what a
 *  directory `includes` loads, before xmake answered and after the root failed to load. What
 *  else counts is where the loaded files are, since an `includes` names a path from the
 *  directory of its file. A `.lua` file that is saved counts when xmake loaded it, as an
 *  `includes` may name any `.lua` file. A `.lua` file that appears, moves, is renamed or goes
 *  counts whatever xmake said, since an `includes` whose file was missing starts to load it.
 *  A directory that moves or is renamed counts when a `.lua` file lies in it. One that goes
 *  counts when a loaded file lay under it: the files in a deleted directory get no event of
 *  their own, and the directory cannot be read once the event is applied.
 *
 *  The places come from the event alone, not from the file: before an event is applied the
 *  file still has its old path and name, and after a deletion it cannot be read. */
internal fun isDescriptionVfsEvent(event: VFileEvent, loaded: Collection<String>): Boolean {
    // A file that appears is not there to be read from the event yet; its name is.
    if (event is VFileCreateEvent) {
        val path = "${event.parent.path}/${event.childName}"
        return !event.isDirectory &&
                (event.childName.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true) ||
                    path.namesLuaFile() && path.isWhereLoadedFilesAre(loaded))
    }
    if (isXMakeLuaVfsEvent(event) || isXMakeLuaContentChangeEvent(event)) return true
    if (event is VFileContentChangeEvent) return loaded.any { FileUtil.pathsEqual(it, event.file.path) }
    if (event is VFileDeleteEvent) {
        val path = event.path
        return path.namesLuaFile() && path.isWhereLoadedFilesAre(loaded) ||
                loaded.any { FileUtil.isAncestor(File(path), File(it), false) }
    }
    val file = event.file ?: return false
    val paths = when (event) {
        is VFileMoveEvent -> listOf("${event.oldParent.path}/${file.name}", "${event.newParent.path}/${file.name}")
        is VFilePropertyChangeEvent ->
            if (event.propertyName == VirtualFile.PROP_NAME) {
                val oldName = event.oldValue as? String ?: return false
                val newName = event.newValue as? String ?: return false
                listOf("${file.parent.path}/$oldName", "${file.parent.path}/$newName")
            } else {
                return false
            }
        else -> return false
    }
    val luaFile = if (file.isDirectory) file.holdsLuaFile() else paths.any { it.namesLuaFile() }
    return luaFile && paths.any { it.isWhereLoadedFilesAre(loaded) }
}

private fun String.namesLuaFile(): Boolean = endsWith(LUA_FILE_SUFFIX, ignoreCase = true)

private fun VirtualFile.holdsLuaFile(): Boolean =
    children.any { if (it.isDirectory) it.holdsLuaFile() else it.name.namesLuaFile() }

/** Whether a file at this path is where xmake loads description files from: under the
 *  directory of one of the [loaded] files, or in a directory one of them lies under. */
private fun String.isWhereLoadedFilesAre(loaded: Collection<String>): Boolean =
    loaded.any { loadedPath ->
        val loadedFile = File(loadedPath)
        val directory = loadedFile.parentFile ?: return@any false
        FileUtil.isAncestor(directory, File(this), false) || FileUtil.isAncestor(File(this), loadedFile, false)
    }
