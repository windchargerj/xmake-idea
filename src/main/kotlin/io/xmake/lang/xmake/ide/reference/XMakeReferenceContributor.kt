package io.xmake.lang.xmake.ide.reference

import com.intellij.patterns.PlatformPatterns
import com.intellij.psi.PsiReferenceContributor
import com.intellij.psi.PsiReferenceRegistrar
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.language.XMakeLanguage

class XMakeReferenceContributor : PsiReferenceContributor() {

    override fun registerReferenceProviders(registrar: PsiReferenceRegistrar) {
        val xmakeElement = PlatformPatterns.psiElement().withLanguage(XMakeLanguage.INSTANCE)
        registrar.registerReferenceProvider(
            PlatformPatterns.psiElement(LuaIdentifier::class.java)
                .withLanguage(XMakeLanguage.INSTANCE),
            XMakeReferenceProvider()
        )
        registrar.registerReferenceProvider(
            xmakeElement,
            XMakeStringReferenceProvider(
                XMakeIncludeReferenceResolver::isReferenceCandidate,
                ::XMakeIncludePsiReference,
            )
        )
        registrar.registerReferenceProvider(
            xmakeElement,
            XMakeStringReferenceProvider(
                XMakeImportReferenceResolver::isReferenceCandidate,
                ::XMakeImportPsiReference,
            )
        )
        registrar.registerReferenceProvider(
            xmakeElement,
            XMakeStringReferenceProvider(
                XMakeDeclaredNameReferenceResolver::isReferenceCandidate,
                ::XMakeDeclaredNamePsiReference,
            )
        )
    }
}
