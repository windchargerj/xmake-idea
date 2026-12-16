package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry

internal object XMakeDomainStructuralCompletionSource {

    fun siblingStructuralEntryCompletions(
        project: Project,
        apiContext: ApiLookupView,
        scopeKinds: Collection<String>,
        prefix: String,
        seenNames: MutableSet<String>,
    ): List<XMakeCompletionCandidate> {
        if (!apiContext.anyScope { it.isConfiguration } || prefix.isBlank()) return emptyList()

        val api = project.xmakeAnalysis.catalog
        val names = DescriptionScopeCallClassifier.structuralEntryNames(scopeKinds)
        // A matching prefix enables the whole group. The lookup filters individual entries.
        if (names.none { it.startsWith(prefix) }) return emptyList()

        return names.mapNotNull { entryName ->
            if (!seenNames.add(entryName)) {
                return@mapNotNull null
            }
            api.findByName(entryName)
                .firstOrNull()
                ?.toApiCompletionEntry()
                ?.let(XMakeCompletionCandidate::Api)
        }
    }
}
