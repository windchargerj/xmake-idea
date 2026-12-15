package io.xmake.lang.xmake.ide.navigation

import com.intellij.model.psi.PsiSymbolDeclaration
import com.intellij.model.psi.PsiSymbolDeclarationProvider
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.editor.navigation.LuaSymbolDeclarationProvider

class XMakeDeclarationProvider : PsiSymbolDeclarationProvider {
    private val delegate = LuaSymbolDeclarationProvider()

    override fun getDeclarations(element: PsiElement, offsetInElement: Int): Collection<PsiSymbolDeclaration> =
        delegate.getDeclarations(element, offsetInElement)
}
