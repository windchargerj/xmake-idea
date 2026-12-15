package io.xmake.lang.xmake.analysis.resolution

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

/** The unqualified names the project answers: an inherited import exposure first, then the
 *  indexed API catalog. */
internal interface UnqualifiedApiSemantics {
    fun findUnqualifiedApi(
        name: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): ApiModel?
}
