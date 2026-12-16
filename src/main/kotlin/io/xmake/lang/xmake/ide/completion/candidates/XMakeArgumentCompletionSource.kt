package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.arguments.ArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.ArgumentRole
import io.xmake.lang.xmake.analysis.arguments.UsedArgumentValues
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.ide.completion.candidates.XMakeCompletionCandidate.EnumValue
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.context.InstanceProperty
import io.xmake.lang.xmake.ide.completion.site.CompletionSite

internal object XMakeArgumentCompletionSource {

    fun instancePropertyCompletions(project: Project, property: InstanceProperty): List<XMakeCompletionCandidate.Name> =
        ArgumentCatalog.instanceProperties(project, property.scope, property.action)
            .map { XMakeCompletionCandidate.Name(it, property.scope) }

    fun enumValueCompletions(
        site: CompletionSite,
        context: CompletionContext.ArgumentValue,
    ): Pair<List<EnumValue>, List<EnumValue>>? {
        val choices = context.enumValues ?: return null
        val parameter = choices.parameter ?: return null
        val used = UsedArgumentValues.collect(site.position, context.calleeName, context.scopeName, context.ordinal)
        return choices.values.map { EnumValue(it, parameter) }.partition { it.name in used }
    }

    fun nameCompletions(site: CompletionSite, role: ArgumentRole): List<XMakeCompletionCandidate.Name> {
        val kind = role.name.removeSuffix("_NAME").lowercase()
        val allValues = ArgumentCatalog.namesFor(site.project, site.position, role)
        val values = visibleDeclaredNameValues(site.position, role, site.semanticView, allValues)
        return values.map { XMakeCompletionCandidate.Name(it, kind) }
    }

    // A short name resolves globally or in a calling namespace. Builtins have no declaration.
    internal fun visibleDeclaredNameValues(
        place: PsiElement?,
        role: ArgumentRole,
        apiContext: ApiLookupView,
        allValues: List<String>,
    ): List<String> {
        val entryKeyword = role.declarationKeyword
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
