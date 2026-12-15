package io.xmake.lang.lua.editor.reference

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.psi.PsiReferenceProvider
import com.intellij.util.ProcessingContext
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles

internal abstract class LuaReferenceProvider protected constructor(
    private val referenceFactory: (LuaIdentifier) -> PsiReference
) : PsiReferenceProvider() {

    final override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext
    ): Array<PsiReference> {
        val identifier = element as? LuaIdentifier ?: return PsiReference.EMPTY_ARRAY
        return if (isReferenceCandidate(identifier)) {
            arrayOf(referenceFactory(identifier))
        } else {
            PsiReference.EMPTY_ARRAY
        }
    }

    private fun isReferenceCandidate(element: LuaIdentifier): Boolean =
        LuaIdentifierRoles.declarationKind(element) == null &&
            !LuaIdentifierRoles.isFunctionDeclarationName(element) &&
            !LuaIdentifierRoles.isAssignmentTarget(element) &&
            !LuaIdentifierRoles.isLocalAttributeName(element) &&
            !LuaIdentifierRoles.isTableKey(element)
}
