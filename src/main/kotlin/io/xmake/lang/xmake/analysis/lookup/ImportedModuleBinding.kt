package io.xmake.lang.xmake.analysis.lookup

import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.analysis.types.toXMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.lang.xmake.script.modules.isModuleLike

/** The exports selected by an import, independent of the names bound to its result. */
interface ImportedModuleBinding {
    val modulePath: ModulePath
    val kind: ImportedObjectKind
    val isLocal: Boolean
    val isCatalogNamespace: Boolean
    val apis: List<ApiModel>
    val memberDeclarations: List<ModuleMemberDeclaration>
}

/** Only the first segment of a written receiver is a binding. */
internal fun ImportedModuleBinding.pathForReceiver(receiverPath: String): ModulePath? {
    if (!kind.isModuleLike) return null
    val suffix = receiverPath.substringAfter('.', "")
    if (suffix.isEmpty()) return modulePath
    // Project modules shadow the entire catalog namespace of the same name.
    return if (isLocal) null else ModulePath("$modulePath.$suffix")
}

interface ModuleMemberDeclaration {
    val name: String

    @RequiresReadLock
    fun resolveDeclarationElement(): PsiElement?
}

/** Assigning a module preserves its exports even when another import has the same type. */
internal data class InferredValue(
    val type: XMakeType,
    val importedModule: ImportedModuleBinding? = null,
) {
    constructor(module: ImportedModuleBinding) : this(module.kind.toXMakeType(module.modulePath), module)
}
