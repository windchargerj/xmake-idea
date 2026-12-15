package io.xmake.lang.xmake.analysis.script.imports

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.script.modules.ModuleImportSpec
import io.xmake.lang.xmake.script.modules.ModulePath

sealed interface PsiImport {
    val declarationElement: PsiElement?
    val modulePath: ModulePath
}

internal val PsiImport.declarationElementPointer: SmartPsiElementPointer<PsiElement>?
    get() = when (this) {
        is PsiModuleImport -> declarationPointer
        is PsiAddImport -> declarationPointer
    }

internal data class PsiModuleImport(
    val spec: ModuleImportSpec,
    val returnCaptureName: String? = null,
    internal val declarationPointer: SmartPsiElementPointer<PsiElement>? = null,
) : PsiImport {
    override val declarationElement: PsiElement?
        get() = declarationPointer?.element

    override val modulePath: ModulePath
        get() = spec.modulePath
}

data class PsiAddImport(
    override val modulePath: ModulePath,
    internal val declarationPointer: SmartPsiElementPointer<PsiElement>? = null,
    val targetDomainType: ConfigurationDomainType,
) : PsiImport {
    override val declarationElement: PsiElement?
        get() = declarationPointer?.element
}
