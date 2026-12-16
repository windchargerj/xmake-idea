package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.imports.syntax.PsiAddImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiModuleImport
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ModuleImportSpec

internal fun PsiImport.bindingInScope(): ImportBinding = when (this) {
    is PsiModuleImport -> ImportBinding(
        modulePath = modulePath,
        receiverName = spec.environmentName,
        captureName = assignmentName,
        inheritsApis = spec.inheritsApis,
        rootDir = spec.rootDir,
        noLocal = spec.noLocal,
    )
    is PsiAddImport -> ImportBinding(
        modulePath = modulePath,
        receiverName = modulePath.value.substringAfterLast('.'),
        // Target scripts resolve add_imports outside the description file's directory.
        noLocal = true,
    )
}

private val ModuleImportSpec.environmentName: String?
    get() = when {
        anonymous -> null
        inheritsApis -> "_super"
        else -> configuredAlias ?: modulePath.value.substringAfterLast('.')
    }
