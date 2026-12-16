package io.xmake.lang.xmake.analysis.description.ownership

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.language.xmakeCatalogSource

/** Builtins are known independently. Only the owning description sees runtime registrations. */
internal fun projectScopeKinds(place: PsiElement): List<String> {
    val snapshot = place.project.xmakeCatalogSource.apiCatalog() as? CatalogSnapshot.Ready ?: return emptyList()
    val kinds = snapshot.value.environment.projectScopeKinds
    return if (kinds.isEmpty() || DescriptionProjects.usesProjectCatalog(place)) kinds else emptyList()
}

/** The shared index also contains the entry and end functions of custom scopes. */
internal inline fun ApiModel.isScopeVisible(scopeKinds: () -> Collection<String>): Boolean {
    val custom = configurationDomainType as? ConfigurationDomainType.Custom ?: return true
    return custom.keyword in scopeKinds()
}
