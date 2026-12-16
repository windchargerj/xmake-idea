package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.editor.completion.LuaCompletionCandidateSource
import io.xmake.lang.lua.editor.completion.LuaNameCompletion
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemantic
import io.xmake.lang.xmake.analysis.description.project.DescriptionFiles
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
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
        if (apiContext.isScript) {
            candidates += XMakeModuleCompletionSource.importedReceiverCompletions(project, file, place, seenNames)
        }

        candidates += XMakeApiCompletionSource.topLevelCallableCompletions(project, apiContext, seenNames)

        candidates += XMakeDomainStructuralCompletionSource.siblingStructuralEntryCompletions(
            project, apiContext, structuralEntryPrefix, seenNames
        )
        candidates += XMakeApiCompletionSource.inheritedCallableCompletions(project, file, place, seenNames)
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
        fun addDeclaration(declaration: LuaNameCompletion) {
            if (seenNames.add(declaration.name)) add(XMakeCompletionCandidate.VisibleDeclaration(declaration))
        }

        val bindings = LuaCompletionCandidateSource.visibleNames(file, place, apiContext.includesEnvironmentBindings)
        val globals = if (apiContext.isScript) emptyList() else DescriptionFiles.globalDeclarationsBefore(place)
        if (globals.isNotEmpty()) {
            // Only lexical bindings shadow includes. Keep both sources in their original completion order.
            val lexicalNames = bindings.asSequence()
                .filterNot { it.isEnvironmentBound }
                .mapTo(hashSetOf()) { it.name }
            for (identifier in globals) {
                if (identifier !is LuaIdentifier) continue
                val name = identifier.text
                if (name in lexicalNames) continue
                val kind = LuaIdentifierRoles.declarationKind(identifier)
                addDeclaration(LuaNameCompletion(name, kind, isEnvironmentBound = true))
            }
        }
        for (binding in bindings) addDeclaration(binding)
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
        if (apiContext.callersUnknown) return@buildSet
        for (scope in apiContext.scopes()) {
            val namespace = scope.root as? DomainRoot.Namespace ?: continue
            add(namespace.identityPath)
        }
    }
}
