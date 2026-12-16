package io.xmake.lang.xmake.ide.completion.candidates

import io.xmake.lang.xmake.analysis.lookup.projectScopeKinds

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry

internal object XMakeDomainStructuralCompletionSource {

    fun shouldIncludeSiblingStructuralEntries(
        project: Project,
        apiContext: ApiLookupView,
        prefix: String
    ): Boolean =
        apiContext.isConfiguration &&
            prefix.isNotBlank() &&
            structuralEntryNames(project).any { entry -> entry.startsWith(prefix) }

    fun siblingStructuralEntryCompletions(
        project: Project,
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate> {
        val api = project.xmakeApi
        return structuralEntryNames(project).mapNotNull { entryName ->
            if (!seenNames.add(entryName)) {
                return@mapNotNull null
            }
            api.findByName(entryName)
                .firstOrNull()
                ?.toApiCompletionEntry()
                ?.let(XMakeCompletionCandidate::Api)
        }
    }

    /** The scopes a description opens by keyword in this project: the built-in ones and those
     *  its xmake registered. */
    private fun structuralEntryNames(project: Project): Set<String> =
        DescriptionScopeCallClassifier.structuralEntryNames(project.xmakeApi.projectScopeKinds)
}
