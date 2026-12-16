package io.xmake.lang.xmake.language

import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.smartReadAction
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.util.FileContentUtilCore
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.lua.dialect.LuaSyntax
import io.xmake.lang.xmake.catalog.api.XMakeEngineCapabilitiesFact
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Project syntax follows the selected Xmake engine unless the user fixes a dialect. */
@Service(Service.Level.PROJECT)
@State(name = "XMakeLuaDialect", storages = [Storage("xmake.xml")])
class ProjectLuaDialect(
    private val project: Project,
    scope: CoroutineScope,
) : PersistentStateComponent<ProjectLuaDialect.State>, ModificationTracker {

    // Settings and engine updates may invalidate syntax caches concurrently.
    private val changes = MutableStateFlow(0L)

    override fun getModificationCount(): Long = changes.value

    data class State(
        /** A null override follows the project's Xmake engine. */
        var luaDialect: LuaDialect? = null,
    )

    @Volatile
    private var myState = State()

    init {
        scope.launch {
            changes.filter { it != 0L }.collectLatest(::reparseXMakeFiles)
        }
    }

    override fun getState(): State = myState

    override fun loadState(state: State) {
        myState = state
    }

    fun fix(dialect: LuaDialect?) {
        val before = syntax()
        myState = State(dialect)
        if (syntax() != before) invalidateSyntax()
    }

    fun luaEngineChanged() {
        if (myState.luaDialect == null) invalidateSyntax()
    }

    private fun invalidateSyntax() = changes.update { it + 1 }

    private suspend fun reparseXMakeFiles(revision: Long) {
        val files = smartReadAction(project) {
            FileTypeIndex.getFiles(XMakeFileType, GlobalSearchScope.allScope(project)).toMutableSet()
        }
        withContext(Dispatchers.EDT) {
            if (project.isDisposed || revision != changes.value) return@withContext
            // Open editors can include files outside the indexed project.
            files.addAll(FileEditorManager.getInstance(project).openFiles)
            FileContentUtilCore.reparseFiles(files.filter { it.isValid && XMakeFileType.isFileOfType(it) })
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
        val environment = project.xmakeCatalogSource.apiSnapshot().environment ?: return null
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
