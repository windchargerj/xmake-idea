package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.editor.completion.LuaCompletionCandidateSource
import io.xmake.lang.lua.editor.completion.LuaNameCompletion
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemantic
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.analysis.description.project.DescriptionFiles
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeCompletionCandidateCollector {

    // Sources claim names in order. A later source cannot replace an earlier candidate.
    fun normalCompletions(
        project: Project,
        apiContext: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement? = null,
        structuralEntryPrefix: String = ""
    ): List<XMakeCompletionCandidate> {
        val seenNames = linkedSetOf<String>()
        val candidates = mutableListOf<XMakeCompletionCandidate>()

        if (!apiContext.isScript) {
            candidates += descriptionGlobalCompletions(place, seenNames)
        }
        candidates += visibleDeclarationCompletions(
            file,
            place,
            seenNames,
            includeEnvironment = apiContext.includesEnvironmentBindings,
        )
        candidates += XMakeModuleCompletionSource.visibleBuiltinModulePathCompletions(project, apiContext, seenNames)

        if (apiContext.isScript) {
            candidates += XMakeModuleCompletionSource.importedReceiverCompletions(project, file, place, seenNames)
        }

        candidates += XMakeApiCompletionSource.topLevelCallableCompletions(project, apiContext, seenNames)

        val structural = XMakeDomainStructuralCompletionSource
        if (structural.shouldIncludeSiblingStructuralEntries(project, apiContext, structuralEntryPrefix)) {
            candidates += structural.siblingStructuralEntryCompletions(project, seenNames)
        }

        candidates += XMakeApiCompletionSource.inheritedCallableCompletions(project, file, place, seenNames)
        candidates += keywordCompletions(seenNames)
        return candidates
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

        val declarations = XMakeDeclarations.keys(place, entryKeyword)
        val namespaces = namespacePathsWhereShortNamesResolve(apiContext)
        val declaredNames = declarations.mapTo(hashSetOf()) { it.name }
        val visible = declarations.asSequence()
            .filter { it.namespacePath in namespaces }
            .map { it.name }
        val builtins = allValues.asSequence().filterNot { it in declaredNames }
        return (visible + builtins)
            .filter { it.isNotBlank() && "::" !in it }
            .distinct()
            .sorted()
            .toList()
    }

    private fun namespacePathsWhereShortNamesResolve(apiContext: ApiLookupView): Set<List<String>> = buildSet {
        add(emptyList())
        if (apiContext.callersUnknown) return@buildSet
        for (scope in apiContext.scopes()) {
            val namespace = scope.root as? DomainRoot.Namespace ?: continue
            add(namespace.identityPath)
        }
    }

    private fun visibleDeclarationCompletions(
        file: XMakeFile?,
        place: PsiElement?,
        seenNames: MutableSet<String>,
        includeEnvironment: Boolean
    ): List<XMakeCompletionCandidate.VisibleDeclaration> =
        LuaCompletionCandidateSource.visibleNames(file, place, includeEnvironment)
            .filter { seenNames.add(it.name) }
            .map(XMakeCompletionCandidate::VisibleDeclaration)

    private fun descriptionGlobalCompletions(
        place: PsiElement?,
        seenNames: MutableSet<String>,
    ): List<XMakeCompletionCandidate.VisibleDeclaration> {
        if (place == null) return emptyList()
        return DescriptionFiles.globalDeclarationsBefore(place).mapNotNull { declaration ->
            val identifier = declaration as? LuaIdentifier ?: return@mapNotNull null
            val completion = LuaNameCompletion(
                name = identifier.text,
                kind = LuaIdentifierRoles.declarationKind(identifier),
            )
            if (!seenNames.add(completion.name)) return@mapNotNull null
            XMakeCompletionCandidate.VisibleDeclaration(completion)
        }
    }

    private fun keywordCompletions(
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate.Keyword> =
        LuaCompletionCandidateSource.keywords()
            .filter(seenNames::add)
            .map(XMakeCompletionCandidate::Keyword)
}
