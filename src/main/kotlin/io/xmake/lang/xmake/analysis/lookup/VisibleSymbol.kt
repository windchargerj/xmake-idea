package io.xmake.lang.xmake.analysis.lookup

import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ModulePath

internal sealed interface VisibleSymbol {
    val value: InferredValue?
    val inferredType: XMakeType? get() = value?.type

    data class LuaBinding(
        val declaration: LuaIdentifier,
        override val value: InferredValue? = null
    ) : VisibleSymbol

    data class ImportedModule(
        val name: String,
        val binding: ImportedModuleBinding,
    ) : VisibleSymbol {
        val modulePath get() = binding.modulePath
        override val value = InferredValue(binding)
    }

    sealed interface Api : VisibleSymbol {
        val api: ApiModel
        override val value: InferredValue? get() = null
    }

    data class InheritedApi(val name: String, override val api: ApiModel) : Api

    data class BuiltinApi(override val api: ApiModel) : Api

    data class BuiltinModule(val modulePath: ModulePath) : VisibleSymbol {
        override val value = InferredValue(XMakeType.Module(modulePath))
    }
}
