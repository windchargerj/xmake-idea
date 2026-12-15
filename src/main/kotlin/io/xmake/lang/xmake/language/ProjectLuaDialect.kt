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

/** The Lua syntax a project's files are parsed with: the dialect its settings fix, else the one
 *  its xmake reports its engine compiles, else Lua 5.5 until it reports. Its modification count
 *  says how often that syntax changed, for what is derived from such files and keeps no tree
 *  of them. */
@Service(Service.Level.PROJECT)
@State(name = "XMakeLuaDialect", storages = [Storage("xmake.xml")])
class ProjectLuaDialect(private val project: Project) :
    PersistentStateComponent<ProjectLuaDialect.State>, ModificationTracker {

    /** Advanced atomically: the settings page and the engine listener can both change the
     *  syntax, and a lost increment would leave a dependent cache holding the old tree. */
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

    /** What the settings page stores: a fixed dialect, or following xmake with null. Files
     *  parsed by another syntax than the one in use now parse again. */
    fun fix(dialect: LuaDialect?) {
        val before = syntax()
        myState.luaDialect = dialect
        if (syntax() != before) parseXMakeLuaFilesAgain()
    }

    /** Files parsed by the engine xmake reported before parse again, by the one it reports now. */
    fun luaEngineChanged() = parseXMakeLuaFilesAgain()

    /** The project's xmake.lua files parse again once the indexes are back. The index read
     *  that finds them by type runs on a pooled thread under a read action: it is a slow
     *  operation the platform forbids on the dispatch thread; the reparse itself stays on
     *  the dispatch thread. Their text stays. */
    private fun parseXMakeLuaFilesAgain() {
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

    /** The line the settings page shows about the dialect in use and where it comes from. */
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

    /** What the engine of the project's xmake answered; null until the catalog carries it. */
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
