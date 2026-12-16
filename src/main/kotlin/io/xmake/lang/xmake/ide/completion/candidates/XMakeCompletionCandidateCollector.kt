package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.editor.completion.LuaCompletionCandidateSource
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemantic
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.luaEnvironment
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeCompletionCandidateCollector {

    // The first source to claim a name determines both its presentation and its insert handler.
    fun normalCompletions(
        project: Project,
        apiContext: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement? = null,
        structuralEntryPrefix: String = ""
    ): List<XMakeCompletionCandidate> {
        val seenNames = linkedSetOf<String>()
        val candidates = mutableListOf<XMakeCompletionCandidate>()

        if (place != null) candidates.addVisibleDeclarations(file, place, apiContext, seenNames)

        candidates += XMakeModuleCompletionSource.visibleBuiltinModulePathCompletions(project, apiContext, seenNames)
        if (apiContext.hasScriptScope) {
            candidates += XMakeModuleCompletionSource.importedReceiverCompletions(project, file, place, seenNames)
        }

        val scopeKinds = (file ?: place)?.let(::projectScopeKinds).orEmpty()
        candidates += XMakeApiCompletionSource.topLevelCallableCompletions(project, apiContext, scopeKinds, seenNames)

        candidates += XMakeDomainStructuralCompletionSource.siblingStructuralEntryCompletions(
            project, apiContext, scopeKinds, structuralEntryPrefix, seenNames
        )
        if (apiContext.hasScriptScope) {
            candidates += XMakeApiCompletionSource.inheritedCallableCompletions(project, file, place, seenNames)
        }
        for (keyword in LuaCompletionCandidateSource.keywords()) {
            if (seenNames.add(keyword)) candidates += XMakeCompletionCandidate.Keyword(keyword)
        }
        return candidates
    }

    private fun MutableList<XMakeCompletionCandidate>.addVisibleDeclarations(
        file: XMakeFile?,
        place: PsiElement,
        apiContext: ApiLookupView,
        seenNames: MutableSet<String>,
    ) {
        for (binding in LuaCompletionCandidateSource.visibleNames(file, place, apiContext.luaEnvironment)) {
            if (seenNames.add(binding.name)) add(XMakeCompletionCandidate.VisibleDeclaration(binding))
        }
    }

    fun luaKeywordCompletions(): List<XMakeCompletionCandidate> =
        LuaCompletionCandidateSource.keywords().map(XMakeCompletionCandidate::Keyword)

    // A short name resolves globally or in a calling namespace. Builtins have no declaration.
    internal fun visibleDeclaredNameValues(
        place: PsiElement?,
        semantic: ArgumentSemantic,
        apiContext: ApiLookupView,
        allValues: List<String>,
    ): List<String> {
        val entryKeyword = semantic.declaredBy
        if (place == null || entryKeyword == null) return allValues

        val namespaces = namespacePathsWhereShortNamesResolve(apiContext)
        val declaredNames = hashSetOf<String>()
        val visibleNames = hashSetOf<String>()
        for ((_, namespacePath, name) in XMakeDeclarations.keys(place, entryKeyword)) {
            declaredNames += name
            if (namespacePath in namespaces) visibleNames += name
        }

        // The catalog mixes declarations and builtins. A hidden declaration must not reappear as a builtin.
        allValues.filterNotTo(visibleNames) { it in declaredNames }
        return visibleNames.filter { it.isNotBlank() && "::" !in it }.sorted()
    }

    private fun namespacePathsWhereShortNamesResolve(apiContext: ApiLookupView): Set<List<String>> = buildSet {
        add(emptyList())
        for (scope in apiContext.possibleScopes) {
            val namespace = scope.root as? DomainRoot.Namespace ?: continue
            add(namespace.identityPath)
        }
    }
}
