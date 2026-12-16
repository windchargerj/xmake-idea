package io.xmake.lang.xmake.analysis.imports.syntax

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.script.modules.ModuleImportSpec
import io.xmake.lang.xmake.script.modules.ModulePath

sealed interface PsiImport {
    val modulePath: ModulePath
    val importCall: PsiElement?
        get() = pointerToImportCall?.element
}

internal val PsiImport.pointerToImportCall: SmartPsiElementPointer<PsiElement>?
    get() = when (this) {
        is PsiModuleImport -> importCallPointer
        is PsiAddImport -> importCallPointer
    }

internal data class PsiModuleImport(
    val spec: ModuleImportSpec,
    val assignmentName: String? = null,
    internal val importCallPointer: SmartPsiElementPointer<PsiElement>? = null,
) : PsiImport {
    override val modulePath: ModulePath
        get() = spec.modulePath
}

data class PsiAddImport(
    override val modulePath: ModulePath,
    internal val importCallPointer: SmartPsiElementPointer<PsiElement>? = null,
    val targetDomainType: ConfigurationDomainType,
) : PsiImport
