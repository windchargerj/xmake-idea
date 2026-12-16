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
import io.xmake.lang.xmake.ide.navigation.XMakeApiDeclarationService
import io.xmake.lang.xmake.ide.navigation.XMakeSyntheticApiDeclaration

internal object ReferenceDeclarationResolver {

    @RequiresReadLock
    fun resolve(identifier: LuaIdentifier, target: ReferenceTarget?): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (!identifier.isValid) return null
        val project = identifier.project
        if (project.isDisposed) return null
        val file = identifier.containingFile ?: return null
        if (!file.isValid || file.project !== project) return null

        if (identifier.isSymbolDeclaration()) {
            return LuaDeclarationOwners.physical(identifier).validFor(project)
        }

        val declaration = when (target) {
            is ReferenceTarget.Declaration -> declarationTarget(target.element)
            is ReferenceTarget.Api ->
                target.importedDeclaration?.let(::declarationTarget)
                    ?: project.service<XMakeApiDeclarationService>().syntheticDeclaration(target.api)
            null -> return null
        }
        return declaration.validFor(project)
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
