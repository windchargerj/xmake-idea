package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer
import io.xmake.lang.xmake.analysis.modules.ResolvedImportedModuleExports
import io.xmake.lang.xmake.script.environment.ImportBinding

internal data class ResolvedImportBinding(
    val binding: ImportBinding,
    val exports: ResolvedImportedModuleExports,
    val declarationPointer: SmartPsiElementPointer<PsiElement>?
)
