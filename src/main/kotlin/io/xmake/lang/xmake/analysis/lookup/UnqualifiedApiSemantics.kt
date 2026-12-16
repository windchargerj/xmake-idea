package io.xmake.lang.xmake.analysis.lookup

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

/** Inherited imports take precedence over the indexed API catalog. */
internal interface UnqualifiedApiSemantics {
    fun findUnqualifiedApi(
        name: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): ApiModel?
}
