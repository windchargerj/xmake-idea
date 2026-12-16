package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.description.ownership.isScopeVisible
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.lookup.UnqualifiedApiSemantics
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

/** A catalog entry for a member needs a receiver unless an import explicitly exposes it. */
internal val ApiModel.isUnqualifiedApi: Boolean
    get() = !isModuleApi && !isInstanceApi

/**
 * Unqualified-name lookup that combines inherited import exposure lookup with the
 * indexed built-in API catalog.
 */
internal class UnqualifiedApiLookup(
    private val lookup: ProjectApiSemantics,
    private val imports: ImportLookup
) : UnqualifiedApiSemantics {
    override fun findUnqualifiedApi(name: String, context: ApiLookupView, file: XMakeFile?, place: PsiElement?): ApiModel? {
        if (context.hasScriptScope && file != null) {
            imports.findInheritedApiExposures(file, name, place)?.primary?.let { return it }
        }

        val anchor = file ?: place
        return lookup.findByName(name)
            .firstOrNull { api ->
                api.isUnqualifiedApi && ApiContextualAvailability.isAvailable(api, context) &&
                    (anchor == null || api.isScopeVisible { projectScopeKinds(anchor) })
            }
    }
}
