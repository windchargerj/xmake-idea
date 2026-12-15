package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.script.imports.PsiAddImport
import io.xmake.lang.xmake.analysis.script.imports.PsiImport
import io.xmake.lang.xmake.analysis.script.imports.PsiModuleImport
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ModuleImportSpec

private val ModuleImportSpec.defaultBoundName: String
    get() = configuredAlias ?: modulePath.value.substringAfterLast('.')

/** The name xmake binds an import under (`core/sandbox/modules/import/core/sandbox/module.lua:544`, `:633`,
 *  `:664-666`): the alias or the module name, `_super` for an inherited one, none for an anonymous one. */
private val ModuleImportSpec.bindingName: String?
    get() = when {
        anonymous -> null
        inheritsApis -> "_super"
        else -> defaultBoundName
    }

/** Reads one import declaration into the bindings it makes. */
internal fun PsiImport.toImportBindings(): List<ImportBinding> = when (this) {
    is PsiModuleImport -> toImportBindings()
    is PsiAddImport -> listOf(toImportBinding())
}

private fun PsiModuleImport.toImportBindings(): List<ImportBinding> = buildList {
    add(
        ImportBinding(
            modulePath = spec.modulePath,
            bindingName = spec.bindingName,
            inheritsApis = spec.inheritsApis,
            rootDir = spec.rootDir,
            noLocal = spec.noLocal,
            isReturnCapture = false
        )
    )
    returnCaptureName?.let { name ->
        add(
            ImportBinding(
                modulePath = spec.modulePath,
                bindingName = name,
                rootDir = spec.rootDir,
                noLocal = spec.noLocal,
                isReturnCapture = true
            )
        )
    }
}

private fun PsiAddImport.toImportBinding(): ImportBinding {
    val bindingName = modulePath.value.substringAfterLast('.')
    return ImportBinding(
        modulePath = modulePath,
        bindingName = bindingName,
        // xmake imports these where the script running at the time looks, which for `config`,
        // `build` and `run` is never the directory of the description file
        // (`core/project/target.lua`, `_instance:script`).
        noLocal = true,
    )
}
