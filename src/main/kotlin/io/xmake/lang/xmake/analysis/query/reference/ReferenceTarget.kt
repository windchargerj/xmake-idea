package io.xmake.lang.xmake.analysis.query.reference

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.catalog.api.ApiModel

/** A declaration in code or an API that may need a synthetic declaration in the IDE. */
internal sealed interface ReferenceTarget {
    /** A physical declaration: a local variable, a label, or an import binding. */
    data class Declaration(val element: PsiElement) : ReferenceTarget

    /** Imported APIs can point directly to the declaration in the module source. */
    data class Api(
        val api: ApiModel,
        val importedDeclaration: PsiElement?
    ) : ReferenceTarget
}
