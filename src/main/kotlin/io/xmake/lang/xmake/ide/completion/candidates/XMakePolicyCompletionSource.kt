package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.knownPolicyNames
import io.xmake.lang.xmake.language.xmakeCatalogSource

internal object XMakePolicyCompletionSource {

    fun policyNameCompletions(
        project: Project,
        prefix: String
    ): List<XMakeCompletionCandidate.PolicyName> =
        project.xmakeCatalogSource.knownPolicyNames().orEmpty()
            .filter { name -> prefix.isBlank() || name.startsWith(prefix, ignoreCase = true) }
            .map(XMakeCompletionCandidate::PolicyName)
}
