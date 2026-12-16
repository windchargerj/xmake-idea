package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry

internal object XMakeDomainStructuralCompletionSource {

    fun siblingStructuralEntryCompletions(
        project: Project,
        apiContext: ApiLookupView,
        prefix: String,
        seenNames: MutableSet<String>,
    ): List<XMakeCompletionCandidate> {
        if (!apiContext.isConfiguration || prefix.isBlank()) return emptyList()

        val api = project.xmakeApi
        val names = DescriptionScopeCallClassifier.structuralEntryNames(api.projectScopeKinds)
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
