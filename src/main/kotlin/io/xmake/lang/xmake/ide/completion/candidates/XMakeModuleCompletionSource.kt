package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.imports.lookup.path.importChildren
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry

internal object XMakeModuleCompletionSource {

    fun importPathCompletions(
        project: Project,
        rawPrefix: String,
        position: PsiElement
    ): List<XMakeCompletionCandidate.ModulePath> {
        val parent = rawPrefix.trim().substringBeforeLast('.', "")
        val segment = importSegmentPrefix(rawPrefix)
        return importChildren(parent, position, project.xmakeAnalysis.catalog::extensionChildModules)
            .filter { segment.isBlank() || it.startsWith(segment, ignoreCase = true) }
            .map(XMakeCompletionCandidate::ModulePath)
    }

    // Selecting a module replaces only the last segment of a dotted path.
    fun importSegmentPrefix(rawPrefix: String): String = rawPrefix.trim().substringAfterLast('.')

    fun nestedModuleCompletions(
        project: Project,
        receiver: MemberReceiver.Module,
        apiContext: ApiLookupView,
    ): List<XMakeCompletionCandidate> {
        val modulePath = receiver.path.value
        val catalog = project.xmakeAnalysis.catalog
        val binding = receiver.exactBinding
        val functions = if (binding != null && !binding.isCatalogNamespace) {
            binding.apis
        } else {
            catalog.moduleFunctions(modulePath, apiContext)
        }
        val children = if (binding?.isLocal == true) emptyList() else catalog.visibleChildModules(modulePath, apiContext)
        return children.map { XMakeCompletionCandidate.Module(it, modulePath) } +
            functions.asMembers(project, modulePath)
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
}
