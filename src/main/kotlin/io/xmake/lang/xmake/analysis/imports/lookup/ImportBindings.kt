package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.script.imports.PsiAddImport
import io.xmake.lang.xmake.analysis.script.imports.PsiImport
import io.xmake.lang.xmake.analysis.script.imports.PsiModuleImport
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ModuleImportSpec

/** The environment binding comes first, even for anonymous imports with no name. */
internal fun PsiImport.bindingsInScope(): List<ImportBinding> = when (this) {
    is PsiModuleImport -> scriptBindings()
    is PsiAddImport -> listOf(
        ImportBinding(
            modulePath = modulePath,
            bindingName = modulePath.value.substringAfterLast('.'),
            // Target scripts resolve add_imports outside the description file's directory.
            noLocal = true,
        )
    )
}

private fun PsiModuleImport.scriptBindings(): List<ImportBinding> = buildList {
    val environmentBinding = ImportBinding(
        modulePath = spec.modulePath,
        bindingName = spec.environmentName,
        inheritsApis = spec.inheritsApis,
        rootDir = spec.rootDir,
        noLocal = spec.noLocal
    )
    add(environmentBinding)
    assignmentName?.let { name ->
        // Capturing the return value does not inherit the module's APIs a second time.
        add(environmentBinding.copy(bindingName = name, inheritsApis = false, isReturnCapture = true))
    }
}

private val ModuleImportSpec.environmentName: String?
    get() = when {
        anonymous -> null
        inheritsApis -> "_super"
        else -> configuredAlias ?: modulePath.value.substringAfterLast('.')
    }
