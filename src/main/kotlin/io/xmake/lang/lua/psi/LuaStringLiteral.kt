package io.xmake.lang.lua.psi

import com.intellij.psi.ContributedReferenceHost
import com.intellij.psi.PsiReference
import com.intellij.psi.impl.source.resolve.reference.ReferenceProvidersRegistry
import com.intellij.psi.tree.IElementType
import org.antlr.intellij.adaptor.psi.ANTLRPsiLeafNode

class LuaStringLiteral(
    type: IElementType?,
    text: CharSequence?
) : ANTLRPsiLeafNode(type, text), ContributedReferenceHost {

    // ANTLR leaf nodes must opt in before platform reference contributors are queried.
    override fun getReference(): PsiReference? = getReferences().firstOrNull()

    override fun getReferences(): Array<PsiReference> =
        ReferenceProvidersRegistry.getReferencesFromProviders(this)
}
