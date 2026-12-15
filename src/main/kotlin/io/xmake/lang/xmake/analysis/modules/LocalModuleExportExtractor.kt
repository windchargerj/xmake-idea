package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import io.xmake.lang.lua.analysis.calls.LuaFunctionDeclaration
import io.xmake.lang.lua.analysis.calls.LuaFunctionDeclarationScanner
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.language.XMakeLanguage
import io.xmake.lang.xmake.language.luaDialect

/** What `import` returns for a module script, read from its PSI alone; malformed or unparseable
 *  text produces no exports. */
object LocalModuleExportExtractor {

    /** The exports of a script xmake loads in a sandbox: its public functions alone. */
    internal fun extractTopLevelPublicFunctionFacts(project: Project, text: String): List<PsiModuleExport> =
        fromText(text, project, LocalModulePsiExportExtraction::publicFunctionDeclarations)

    /** The exports of a script xmake loads without a sandbox: both of its export lists. */
    internal fun extractReturnedTableFacts(project: Project, text: String): List<PsiModuleExport> =
        fromText(text, project, { it.publicFunctionDeclarations + it.tableMemberDeclarations })

    /** The exports of a module the IDE holds no PSI for. Every identifier of a file that
     *  imports it asks for them, so its text is read once per state of the module file, of the
     *  catalog and of the Lua dialect in use. */
    internal fun extractTopLevelPublicFunctionFacts(project: Project, moduleFile: VirtualFile): List<PsiModuleExport> =
        fromFile(moduleFile, PUBLIC_FUNCTIONS_FROM_TEXT, project, LocalModuleExportExtractor::extractTopLevelPublicFunctionFacts)

    internal fun extractReturnedTableFacts(project: Project, moduleFile: VirtualFile): List<PsiModuleExport> =
        fromFile(moduleFile, RETURNED_TABLE_FROM_TEXT, project, LocalModuleExportExtractor::extractReturnedTableFacts)

    internal fun extractTopLevelPublicFunctionFacts(file: PsiFile): List<PsiModuleExport> =
        LocalModulePsiExportCache.get(file)?.publicFunctionDeclarations.orEmpty()

    internal fun extractReturnedTableFacts(file: PsiFile): List<PsiModuleExport> =
        LocalModulePsiExportCache.get(file)
            ?.let { it.publicFunctionDeclarations + it.tableMemberDeclarations }
            .orEmpty()

    private fun fromFile(
        moduleFile: VirtualFile,
        key: Key<Pair<Project, CachedValue<List<PsiModuleExport>>>>,
        project: Project,
        read: (Project, String) -> List<PsiModuleExport>,
    ): List<PsiModuleExport> {
        val cached: CachedValue<List<PsiModuleExport>> =
            moduleFile.getUserData(key)?.takeIf { it.first === project }?.second
                ?: CachedValuesManager.getManager(project)
                    .createCachedValue(
                        {
                            CachedValueProvider.Result.create(
                                read(project, textOf(moduleFile)),
                                moduleFile.contentOf(),
                                project.xmakeApi.apiModificationTracker,
                                project.luaDialect,
                            )
                        },
                        false,
                    )
                    .also { moduleFile.putUserData(key, project to it) }
        return cached.value
    }

    private fun textOf(moduleFile: VirtualFile): String =
        FileDocumentManager.getInstance().getDocument(moduleFile)?.text
            ?: moduleFile.inputStream.use { input -> input.reader().readText() }

    private fun fromText(
        text: String,
        project: Project,
        exportsOf: (LocalModulePsiExportExtraction) -> List<PsiModuleExport>,
    ): List<PsiModuleExport> {
        val extraction = LocalModuleTextPsiParser.parse(text, project)?.let(LocalModulePsiExportCache::get)
            ?: return emptyList()
        return exportsOf(extraction).map(PsiModuleExport::toDetachedLocalModuleExport)
    }

    private val PUBLIC_FUNCTIONS_FROM_TEXT =
        Key.create<Pair<Project, CachedValue<List<PsiModuleExport>>>>("xmake.module.text.public")

    private val RETURNED_TABLE_FROM_TEXT =
        Key.create<Pair<Project, CachedValue<List<PsiModuleExport>>>>("xmake.module.text.returned")
}

internal object LocalModuleTextPsiParser {

    private val LOG = logger<LocalModuleTextPsiParser>()

    fun parse(text: String, project: Project? = null): PsiFile? =
        try {
            val resolvedProject = project
                ?: ProjectManager.getInstance().openProjects.firstOrNull()
                ?: ProjectManager.getInstance().defaultProject
            PsiFileFactory.getInstance(resolvedProject).createFileFromText(
                "module.lua",
                XMakeLanguage,
                text
            )
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            LOG.warn("Parsing module text failed; the module answers as no exports", e)
            null
        }
}

internal object LocalModulePsiExportCache {

    private val TOP_LEVEL_PUBLIC_FUNCTIONS_KEY =
        Key.create<CachedValue<LocalModulePsiExportExtraction?>>("xmake.local.module.public.functions")

    /** What the file's own content, the catalog and the Lua dialect in use make of its
     *  exports; an edit of any other file leaves them as they were read. */
    fun get(file: PsiFile): LocalModulePsiExportExtraction? =
        CachedValuesManager.getCachedValue(file, TOP_LEVEL_PUBLIC_FUNCTIONS_KEY) {
            val api: ProjectApiSemantics = file.project.xmakeApi
            CachedValueProvider.Result.create(
                LocalModulePsiExportScanner.scan(file, api.scriptTopLevelApiNames()),
                file.contentOf(),
                api.apiModificationTracker,
                file.project.luaDialect,
            )
        }
}

/** The two export lists a module script carries. Which one `import` returns depends on how xmake
 *  loads the script, which `LocalModuleExportsAssembler.extract` decides. */
internal data class LocalModulePsiExportExtraction(
    val publicFunctionDeclarations: List<PsiModuleExport>,
    val tableMemberDeclarations: List<PsiModuleExport>,
)

internal object LocalModulePsiExportScanner {

    private val MODULE_TABLE_INIT =
        Regex("""local\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(?:\1\s+or\s+)?\{\s*\}""")
    private val MODULE_MEMBER_ASSIGN =
        Regex("""([A-Za-z_][A-Za-z0-9_]*)\.([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.+)""")

    fun scan(file: PsiFile, scriptTopLevelApiNames: Set<String>): LocalModulePsiExportExtraction? {
        val scan = LuaFunctionDeclarationScanner.scan(file) ?: return null
        val publicFunctions = scan.declarations
            .asSequence()
            .filter { it.isTopLevelScope }
            .filterNot { it.isLocalFunction }
            .filter { it.path.size == 1 }
            .filter { isPublic(it.name, scriptTopLevelApiNames) }
            .distinctBy { it.name }
            .toList()
        val moduleTableNames = scan.statements.mapNotNull(::moduleTableName).toSet()
        val tableMembers = scan.declarations
            .asSequence()
            .filter { it.isTopLevelScope }
            .filterNot { it.isLocalFunction }
            .filter { it.path.size == 2 && it.path[0] in moduleTableNames }
            .filter { isPublic(it.name, scriptTopLevelApiNames) }
            .distinctBy { it.name }
            .toList()
        val functionNames = tableMembers.map(LuaFunctionDeclaration::name).toSet()
        val assignedMembers = scan.statements
            .mapNotNull { moduleMemberAssignmentName(it, moduleTableNames) }
            .filter { it !in functionNames && isPublic(it, scriptTopLevelApiNames) }
            .distinct()
        return LocalModulePsiExportExtraction(
            publicFunctionDeclarations = publicFunctions.map(::exportOf),
            tableMemberDeclarations = tableMembers.map(::exportOf) + assignedMembers.map(PsiModuleExport::detached),
        )
    }

    private fun isPublic(name: String, scriptTopLevelApiNames: Set<String>): Boolean =
        isPublicModuleFunctionName(name, scriptTopLevelApiNames)

    private fun exportOf(declaration: LuaFunctionDeclaration): PsiModuleExport =
        declaration.declarationElement
            ?.let { PsiModuleExport.fromPsi(declaration.name, it) }
            ?: PsiModuleExport.detached(declaration.name)

    private fun isTopLevel(statement: LuaStatement): Boolean =
        statement.parent.let { scope -> scope is LuaChunk || (scope is LuaBlock && scope.parent is LuaChunk) }

    private fun moduleTableName(statement: LuaStatement): String? {
        if (!isTopLevel(statement)) return null
        return MODULE_TABLE_INIT.matchEntire(statement.text.trim())?.groupValues?.get(1)
    }

    private fun moduleMemberAssignmentName(statement: LuaStatement, moduleTableNames: Set<String>): String? {
        if (!isTopLevel(statement) || moduleTableNames.isEmpty()) return null
        val match = MODULE_MEMBER_ASSIGN.matchEntire(statement.text.trim()) ?: return null
        return match.groupValues[2].takeIf { match.groupValues[1] in moduleTableNames }
    }
}

internal fun isPublicModuleFunctionName(name: String, scriptTopLevelApiNames: Set<String>): Boolean =
    LuaFunctionDeclarationScanner.isSimpleFunctionName(name) &&
        !name.startsWith("_") &&
        name !in scriptTopLevelApiNames

internal fun PsiModuleExport.toDetachedLocalModuleExport(): PsiModuleExport =
    PsiModuleExport.detached(
        name = name,
        declarationOffset = declarationOffset,
        declarationText = declarationText
    )
