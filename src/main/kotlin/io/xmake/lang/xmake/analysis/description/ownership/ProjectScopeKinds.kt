package io.xmake.lang.xmake.analysis.description.ownership

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

/** Builtins are known independently. Only the owning description sees runtime registrations. */
internal fun projectScopeKinds(place: PsiElement): List<String> =
    DescriptionProjects.runtimeEnvironment(place)?.projectScopeKinds.orEmpty()

/** The shared index also contains the entry and end functions of custom scopes. */
internal inline fun ApiModel.isScopeVisible(scopeKinds: () -> Collection<String>): Boolean {
    val custom = configurationScopeKind as? ConfigurationScopeKind.Custom ?: return true
    return custom.keyword in scopeKinds()
}
