package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.editor.completion.LuaCompletionCandidateSource
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.imports.importsAt
import io.xmake.lang.xmake.analysis.names.luaEnvironment
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeIdentifierCompletionSource {

    // The first source to claim a name determines both its presentation and its insert handler.
    fun identifierCompletions(
        project: Project,
        apiContext: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement? = null,
        structuralEntryPrefix: String = ""
    ): List<XMakeCompletionCandidate> {
        val seenNames = linkedSetOf<String>()
        val candidates = mutableListOf<XMakeCompletionCandidate>()

        if (place != null) candidates.addVisibleDeclarations(file, place, apiContext, seenNames)

        val source = file ?: place?.containingFile as? XMakeFile
        if (apiContext.hasScriptScope && source != null) {
            val imports = source.importsAt(place)
            for (name in imports.importedNames.sorted()) {
                if (seenNames.add(name)) candidates += XMakeCompletionCandidate.Module(name, "imported module")
            }
            candidates += imports.inheritedCallableApis.newCallables(seenNames)
        }

        candidates += XMakeModuleCompletionSource.visibleBuiltinModulePathCompletions(project, apiContext, seenNames)
        val scopeKinds = (file ?: place)?.let(::projectScopeKinds).orEmpty()
        candidates += XMakeApiCompletionSource.topLevelCallableCompletions(project, apiContext, scopeKinds, seenNames)

        candidates += XMakeDomainStructuralCompletionSource.siblingStructuralEntryCompletions(
            project, apiContext, scopeKinds, structuralEntryPrefix, seenNames
        )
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
}
