package io.xmake.lang.xmake.analysis.lookup

import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ModulePath

internal sealed interface VisibleSymbol {
    val inferredType: XMakeType?

    data class LuaBinding(
        val declaration: LuaIdentifier,
        override val inferredType: XMakeType? = null
    ) : VisibleSymbol

    data class ImportedModule(
        val name: String,
        val modulePath: ModulePath,
        override val inferredType: XMakeType
    ) : VisibleSymbol

    sealed interface Api : VisibleSymbol {
        val api: ApiModel
        override val inferredType: XMakeType? get() = null
    }

    data class InheritedApi(val name: String, override val api: ApiModel) : Api

    data class BuiltinApi(override val api: ApiModel) : Api

    data class BuiltinModule(val modulePath: ModulePath) : VisibleSymbol {
        override val inferredType = XMakeType.Module(modulePath)
    }
}
