package io.xmake.lang.xmake.analysis.project

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

/** XMake names in the current scope, after the caller has checked Lua bindings. */
internal interface ProjectNames {
    fun resolve(
        name: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): VisibleSymbol?

    fun findUnqualifiedApi(
        name: String,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): ApiModel? = (resolve(name, context, file, place) as? VisibleSymbol.Api)?.api
}
