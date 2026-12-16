package io.xmake.lang.xmake.language

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.util.FileContentUtilCore
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.lua.dialect.LuaSyntax
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.XMakeEngineCapabilitiesFact
import java.util.concurrent.atomic.AtomicLong

/** Project syntax follows the selected Xmake engine unless the user fixes a dialect. */
@Service(Service.Level.PROJECT)
@State(name = "XMakeLuaDialect", storages = [Storage("xmake.xml")])
class ProjectLuaDialect(private val project: Project) :
    PersistentStateComponent<ProjectLuaDialect.State>, ModificationTracker {

    // Settings and engine updates may invalidate syntax caches concurrently.
    private val changes = AtomicLong()

    override fun getModificationCount(): Long = changes.get()

    data class State(
        /** The Lua dialect the project's files are parsed as; null follows what its xmake reports. */
        var luaDialect: LuaDialect? = null,
    )

    private var myState = State()

    override fun getState(): State = myState

    override fun loadState(state: State) {
        myState = state
    }

    fun fix(dialect: LuaDialect?) {
        val before = syntax()
        myState.luaDialect = dialect
        if (syntax() != before) reparseXMakeFiles()
    }

    fun luaEngineChanged() = reparseXMakeFiles()

    // Query the file index off the dispatch thread, then reparse on it once indexing finishes.
    private fun reparseXMakeFiles() {
        changes.incrementAndGet()
        ApplicationManager.getApplication().executeOnPooledThread {
            val indexed = ReadAction.compute<List<VirtualFile>, RuntimeException> {
                FileTypeIndex.getFiles(XMakeFileType, GlobalSearchScope.allScope(project)).toList()
            }
            ApplicationManager.getApplication().invokeLater({
                if (!project.isDisposed) {
                    DumbService.getInstance(project).runWhenSmart {
                        val files = indexed + FileEditorManager.getInstance(project).openFiles
                        FileContentUtilCore.reparseFiles(files.filter { it.fileType === XMakeFileType })
                    }
                }
            }, ModalityState.nonModal())
        }
    }

    fun syntax(): LuaSyntax =
        myState.luaDialect?.syntax
            ?: reportedEngine()?.syntax
            ?: LuaDialect.LUA_5_5.syntax

    /** Settings summary of the effective dialect and its source. */
    fun inUse(): String {
        val fixed = myState.luaDialect
        val reported = reportedEngine()
        val reportedBy = "xmake ${reported?.xmakeVersion.orEmpty()}".trim()
        return when {
            fixed != null && reported != null ->
                "In use: ${fixed.label}, fixed here; $reportedBy reports ${LuaDialect.of(reported.syntax).label}"
            fixed != null -> "In use: ${fixed.label}, fixed here"
            reported != null -> "In use: ${LuaDialect.of(reported.syntax).label}, reported by $reportedBy"
            else -> "In use: Lua 5.5, until the project's xmake reports its engine"
        }
    }

    private fun reportedEngine(): ReportedEngine? {
        val environment = (project.xmakeCatalogSource.apiCatalog() as? CatalogSnapshot.Ready)
            ?.value?.environment
            ?: return null
        val engine = environment.engine ?: return null
        return ReportedEngine(engine.toSyntax(), environment.xmakeVersion)
    }

    private fun XMakeEngineCapabilitiesFact.toSyntax(): LuaSyntax = LuaSyntax(
        integerDivision = integerDivision,
        bitwise = bitwise,
        gotoAndLabels = gotoAndLabels,
        attributes = attributes,
        globalDeclarations = globalDeclarations,
        namedVararg = namedVararg,
        globalIsName = globalAsName,
    )

    private data class ReportedEngine(val syntax: LuaSyntax, val xmakeVersion: String?)
}

val Project.luaDialect: ProjectLuaDialect
    get() = service()
