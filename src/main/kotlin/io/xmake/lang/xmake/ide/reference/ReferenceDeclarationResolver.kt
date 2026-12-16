package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.LuaNameVisibility.isSymbolDeclaration
import io.xmake.lang.lua.psi.LuaDeclarationOwners
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.query.reference.ReferenceTarget
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceSemantics
import io.xmake.lang.xmake.ide.navigation.XMakeApiDeclarationService
import io.xmake.lang.xmake.ide.navigation.XMakeSyntheticApiDeclaration

internal object ReferenceDeclarationResolver {

    @RequiresReadLock
    fun resolve(identifier: LuaIdentifier, referenceSemantics: IdentifierReferenceSemantics): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (!identifier.isValid) return null
        val project = identifier.project
        if (project.isDisposed) return null
        val file = identifier.containingFile ?: return null
        if (!file.isValid || file.project !== project) return null

        if (identifier.isSymbolDeclaration()) {
            return LuaDeclarationOwners.physical(identifier).validFor(project)
        }

        if (
            !referenceSemantics.isReferenceCandidate &&
            referenceSemantics.target == null
        ) {
            return null
        }

        return resolveDeclaration(identifier, referenceSemantics.target)
            .validFor(project)
    }

    private fun resolveDeclaration(
        identifier: LuaIdentifier,
        resolution: ReferenceTarget?
    ): PsiElement? {
        return when (resolution) {
            is ReferenceTarget.Declaration -> declarationTarget(resolution.element)
            is ReferenceTarget.Api ->
                resolution.importedDeclaration?.let(::declarationTarget)
                    ?: identifier.project.service<XMakeApiDeclarationService>().syntheticDeclaration(resolution.api)

            null -> null
        }
    }

    private fun declarationTarget(element: PsiElement): PsiElement =
        LuaDeclarationOwners.nameIdentifier(element)
            ?.let(LuaDeclarationOwners::physical)
            ?: element

    private fun PsiElement?.validFor(project: Project): PsiElement? =
        this?.takeIf { element ->
            element.isValid &&
                element.project === project &&
                element.containingFile?.isValid != false
        }

    fun isSyntheticApiDeclaration(element: PsiElement?): Boolean =
        element is XMakeSyntheticApiDeclaration &&
            element.project.service<XMakeApiDeclarationService>().isSyntheticApiDeclaration(element)

    fun syntheticApiFullName(element: PsiElement?): String? =
        (element as? XMakeSyntheticApiDeclaration)?.let { synthetic ->
            synthetic.project.service<XMakeApiDeclarationService>().syntheticApiFullName(synthetic)
        }
}
