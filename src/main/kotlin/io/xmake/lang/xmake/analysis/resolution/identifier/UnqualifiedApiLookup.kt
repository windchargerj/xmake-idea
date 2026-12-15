package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.context.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.resolution.UnqualifiedApiSemantics
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

/**
 * Unqualified-name lookup that combines inherited import exposure lookup with the
 * indexed built-in API catalog.
 */
internal class UnqualifiedApiLookup(
    private val lookup: ProjectApiSemantics,
    private val imports: ImportLookup
) : UnqualifiedApiSemantics {
    override fun findUnqualifiedApi(name: String, context: ApiLookupView, file: XMakeFile?, place: PsiElement?): ApiModel? {
        if (context.scopes().any { it.isScript } && file != null) {
            imports.findInheritedApiExposures(file, name, place)?.primary?.let { return it }
        }

        return lookup.findByName(name)
            .firstOrNull { api ->
                ApiContextualAvailability.isAvailable(api, context) &&
                    !api.isModuleApi &&
                    !api.isInstanceApi
            }
    }
}
