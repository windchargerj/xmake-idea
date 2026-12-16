package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeModuleCompletionSource {

    fun importPathCompletions(
        project: Project,
        rawPrefix: String,
        position: PsiElement
    ): List<XMakeCompletionCandidate.ModulePath> {
        val parent = rawPrefix.trim().substringBeforeLast('.', "")
        val segment = importSegmentPrefix(rawPrefix)
        return project.xmakeAnalysis.modules.importChildren(parent, position)
            .filter { segment.isBlank() || it.startsWith(segment, ignoreCase = true) }
            .map(XMakeCompletionCandidate::ModulePath)
    }

    // Selecting a module replaces only the last segment of a dotted path.
    fun importSegmentPrefix(rawPrefix: String): String = rawPrefix.trim().substringAfterLast('.')

    fun nestedModuleCompletions(
        project: Project,
        module: CompletionContext.MemberAccess.Module,
        apiContext: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement? = null,
    ): List<XMakeCompletionCandidate> {
        val modulePath = module.modulePath
        val modules = project.xmakeAnalysis.modules
        val members = if (module.receiver != null) {
            modules.completionMembers(module.receiver, apiContext)
        } else {
            modules.completionMembers(module.receiverPath, apiContext, file, place)
        }
        return members.children.map { XMakeCompletionCandidate.Module(it, modulePath) } +
            members.functions.asMembers(project, modulePath)
    }

    private fun List<ApiModel>.asMembers(project: Project, modulePath: String): List<XMakeCompletionCandidate.Api> =
        map { function ->
            val entry = function.toApiCompletionEntry(
                typeText = modulePath,
                insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES,
                project = project,
            )
            XMakeCompletionCandidate.Api(entry)
        }

    fun visibleBuiltinModulePathCompletions(
        project: Project,
        apiContext: ApiLookupView,
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate> =
        project.xmakeAnalysis.catalog.visibleBuiltinModulePaths(apiContext)
            .sorted()
            .filter(seenNames::add)
            .map { XMakeCompletionCandidate.Module(it, "module") }

    fun importedReceiverCompletions(
        project: Project,
        file: XMakeFile?,
        place: PsiElement?,
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate> {
        val sourceFile = file ?: (place?.containingFile as? XMakeFile) ?: return emptyList()
        return project.xmakeAnalysis.imports.importedReceiverNames(sourceFile, place)
            .sorted()
            .filter(seenNames::add)
            .map { XMakeCompletionCandidate.Module(it, "imported module") }
    }
}
