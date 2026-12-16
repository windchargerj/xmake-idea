package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import io.xmake.lang.lua.analysis.calls.LuaFunctionDeclaration
import io.xmake.lang.lua.analysis.calls.LuaFunctionDeclarationScanner
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.LuaVariableList
import io.xmake.lang.lua.psi.shape.LuaAssignmentInitializerShapes
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.language.XMakeLanguage
import io.xmake.lang.xmake.language.luaDialect

/** What `import` returns for a module script, read from its PSI alone; malformed or unparseable
 *  text produces no exports. */
object LocalModuleExportExtractor {

    /** The exports of a script xmake loads in a sandbox: its public functions alone. */
    internal fun extractTopLevelPublicFunctionFacts(project: Project, text: String): List<PsiModuleExport> =
        fromText(text, project, LuaExportDeclarations::publicFunctionDeclarations)

    /** The return value of a script xmake loads without a sandbox: only its table members.
     *  A top-level public function is another global in the loading environment, so it is not
     *  part of the returned module value. */
    internal fun extractReturnedTableFacts(project: Project, text: String): List<PsiModuleExport> =
        fromText(text, project, LuaExportDeclarations::tableMemberDeclarations)

    /** Files without XMake PSI share cached text extraction within a project. */
    internal fun extractTopLevelPublicFunctionFacts(project: Project, moduleFile: VirtualFile): List<PsiModuleExport> =
        fromFile(moduleFile, PUBLIC_FUNCTIONS_FROM_TEXT, project, LocalModuleExportExtractor::extractTopLevelPublicFunctionFacts)

    internal fun extractReturnedTableFacts(project: Project, moduleFile: VirtualFile): List<PsiModuleExport> =
        fromFile(moduleFile, RETURNED_TABLE_FROM_TEXT, project, LocalModuleExportExtractor::extractReturnedTableFacts)

    internal fun extractTopLevelPublicFunctionFacts(file: PsiFile): List<PsiModuleExport> =
        LocalModulePsiExportCache.get(file)?.publicFunctionDeclarations.orEmpty()

    internal fun extractReturnedTableFacts(file: PsiFile): List<PsiModuleExport> =
        LocalModulePsiExportCache.get(file)?.tableMemberDeclarations.orEmpty()

    private fun fromFile(
        moduleFile: VirtualFile,
        key: Key<Pair<Project, CachedValue<List<PsiModuleExport>>>>,
        project: Project,
        read: (Project, String) -> List<PsiModuleExport>,
    ): List<PsiModuleExport> {
        // Virtual files can be shared by projects with different catalogs and dialects.
        val existing = moduleFile.getUserData(key)
        if (existing != null && existing.first === project) return existing.second.value

        val cached: CachedValue<List<PsiModuleExport>> = CachedValuesManager.getManager(project).createCachedValue(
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
        moduleFile.putUserData(key, project to cached)
        return cached.value
    }

    private fun textOf(moduleFile: VirtualFile): String =
        FileDocumentManager.getInstance().getDocument(moduleFile)?.text
            ?: moduleFile.inputStream.use { input -> input.reader().readText() }

    private fun fromText(
        text: String,
        project: Project,
        exportsOf: (LuaExportDeclarations) -> List<PsiModuleExport>,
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

    fun parse(text: String, project: Project): PsiFile? =
        try {
            PsiFileFactory.getInstance(project).createFileFromText(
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
        Key.create<CachedValue<LuaExportDeclarations?>>("xmake.local.module.public.functions")

    // Edits to unrelated files must leave this module's exports cached.
    fun get(file: PsiFile): LuaExportDeclarations? =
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
 *  loads the script, which `LuaModuleExports.extract` decides. */
internal data class LuaExportDeclarations(
    val publicFunctionDeclarations: List<PsiModuleExport>,
    val tableMemberDeclarations: List<PsiModuleExport>,
)

internal object LocalModulePsiExportScanner {

    fun scan(file: PsiFile, scriptTopLevelApiNames: Set<String>): LuaExportDeclarations? {
        val scan = LuaFunctionDeclarationScanner.scan(file) ?: return null
        val moduleTables = scan.statements.mapNotNull(::moduleTableName).toSet()
        val publicFunctions = scan.declarations.filter { declaration ->
            declaration.isTopLevelScope && !declaration.isLocalFunction &&
                isPublicModuleFunctionName(declaration.name, scriptTopLevelApiNames)
        }
        val globals = publicFunctions.filter { it.path.size == 1 }.distinctBy { it.name }
        val methods = publicFunctions
            .filter { it.path.size == 2 && it.path.first() in moduleTables }
            .distinctBy { it.name }

        // A function declaration provides a navigation target and takes precedence over an assignment.
        val methodNames = methods.mapTo(mutableSetOf()) { it.name }
        val fields = scan.statements
            .mapNotNull { moduleMemberAssignmentName(it, moduleTables) }
            .filter { it !in methodNames && isPublicModuleFunctionName(it, scriptTopLevelApiNames) }
            .distinct()
        return LuaExportDeclarations(
            publicFunctionDeclarations = globals.map(::exportOf),
            tableMemberDeclarations = methods.map(::exportOf) + fields.map(PsiModuleExport::detached),
        )
    }

    private fun exportOf(declaration: LuaFunctionDeclaration): PsiModuleExport =
        declaration.declarationElement
            ?.let { PsiModuleExport.fromPsi(declaration.name, it) }
            ?: PsiModuleExport.detached(declaration.name)

    private fun isTopLevel(statement: LuaStatement): Boolean =
        statement.parent.let { scope -> scope is LuaChunk || (scope is LuaBlock && scope.parent is LuaChunk) }

    private fun moduleTableName(statement: LuaStatement): String? {
        if (!isTopLevel(statement)) return null
        val attributeNameList = PsiTreeUtil.getChildOfType(statement, LuaAttributeNameList::class.java)
            ?: return null
        val name = attributeNameList.children.filterIsInstance<LuaIdentifier>().singleOrNull()
            ?.takeIf(LuaIdentifierRoles::isLocalVariable)
            ?: return null
        val initializer = LuaAssignmentInitializerShapes.initializerExpression(name) ?: return null
        return name.name.takeIf { isEmptyModuleTable(name.name, initializer) }
    }

    // Only single assignments of the form M.member = ... contribute fields.
    private fun moduleMemberAssignmentName(statement: LuaStatement, moduleTableNames: Set<String>): String? {
        if (!isTopLevel(statement) || moduleTableNames.isEmpty()) return null
        val target = PsiTreeUtil.getChildOfType(statement, LuaVariableList::class.java)
            ?.children?.singleOrNull()
            ?: return null
        val tableName = LuaPsiVisibleLeaves.firstWithin(target) as? LuaIdentifier ?: return null
        val firstDot = LuaPsiVisibleLeaves.nextWithin(tableName, target)?.takeIf { it.text == "." } ?: return null
        val memberName = LuaPsiVisibleLeaves.nextWithin(firstDot, target) as? LuaIdentifier ?: return null
        if (LuaPsiVisibleLeaves.nextWithin(memberName, target) != null) return null
        return memberName.name.takeIf { tableName.name in moduleTableNames }
    }

    // Core modules may reuse an existing global with `local M = M or {}`.
    private fun isEmptyModuleTable(name: String, initializer: PsiElement): Boolean {
        val table = LuaStaticTableConstructors.table(initializer)
            ?: PsiTreeUtil.findChildOfType(initializer, LuaTableConstructor::class.java)
            ?: return false
        if (PsiTreeUtil.getChildOfType(table, LuaFieldList::class.java) != null) return false

        val leaves = generateSequence(LuaPsiVisibleLeaves.firstWithin(initializer)) { current ->
            LuaPsiVisibleLeaves.nextWithin(current, initializer)
        }.map { leaf -> leaf.text }.toList()
        return leaves == listOf("{", "}") || leaves == listOf(name, "or", "{", "}")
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
