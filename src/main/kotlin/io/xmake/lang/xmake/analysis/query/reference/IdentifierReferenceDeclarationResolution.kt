package io.xmake.lang.xmake.analysis.query.reference

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.catalog.api.ApiModel

/** The declaration an identifier's reference answers, carrying its PSI. */
internal sealed interface IdentifierReferenceDeclarationResolution {
    /** A physical declaration: a local variable, a label, or an import binding. */
    data class Element(val element: PsiElement) : IdentifierReferenceDeclarationResolution

    /** An API entry; [virtualElement] is the PSI to navigate to when the catalog offers one. */
    data class Api(
        val api: ApiModel,
        val virtualElement: PsiElement?
    ) : IdentifierReferenceDeclarationResolution
}
