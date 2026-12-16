package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.project.xmakeApi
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
        return project.xmakeApi.importChildModules(parent, position)
            .filter { segment.isBlank() || it.startsWith(segment, ignoreCase = true) }
            .map(XMakeCompletionCandidate::ModulePath)
    }

    // Selecting a module replaces only the last segment of a dotted path.
    fun importSegmentPrefix(rawPrefix: String): String = rawPrefix.trim().substringAfterLast('.')

    fun nestedModuleCompletions(
        project: Project,
        memberAccess: CompletionContext.MemberAccess,
        apiContext: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement? = null,
    ): List<XMakeCompletionCandidate> {
        val modulePath = memberAccess.receiverPath
        val api = project.xmakeApi
        val functions = if (memberAccess.allowImportedModuleApiFallback) {
            api.visibleModuleFunctionsIncludingImportedModuleApi(modulePath, apiContext, file, place)
        } else {
            api.visibleModuleFunctions(modulePath, apiContext, file, place)
        }
        val members = functions.asMembers(project, modulePath)
        val children = api.visibleChildModulesForReceiver(modulePath, apiContext, file, place)
        val visible = api.isVisibleModulePath(modulePath, apiContext, file, place)
        val script = if (apiContext.isScript) apiContext else place?.let(LookupContext::at)

        // Even an empty visible module shadows an extension with the same path.
        if (visible || members.isNotEmpty() || children.isNotEmpty()) {
            return children.map { XMakeCompletionCandidate.Module(it, modulePath) } + members
        }

        // An import alias may already have resolved to its canonical extension path.
        if (script == null || !script.isScript || !api.isExtensionModulePath(modulePath)) return emptyList()
        val indexed = api.indexedModuleFunctions(modulePath, script).asMembers(project, modulePath)
        return api.extensionChildModules(modulePath).map { XMakeCompletionCandidate.Module(it, modulePath) } + indexed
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
        project.xmakeApi.visibleBuiltinModulePaths(apiContext)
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
        return project.xmakeApi.importedReceiverNames(sourceFile, place)
            .sorted()
            .filter(seenNames::add)
            .map { XMakeCompletionCandidate.Module(it, "imported module") }
    }
}
