package io.xmake.lang.xmake.analysis.symbol.visible

import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.source.SemanticLocation
import io.xmake.lang.xmake.script.modules.ModulePath

internal sealed interface VisibleSymbol {
    val inferredType: XMakeType?

    data class LuaBinding(
        val declaration: LuaIdentifier,
        override val inferredType: XMakeType?
    ) : VisibleSymbol

    data class ImportedModule(
        val name: String,
        val modulePath: ModulePath,
        override val inferredType: XMakeType,
        val bindingLocation: SemanticLocation?
    ) : VisibleSymbol

    data class InheritedApi(
        val name: String,
        val api: ApiModel
    ) : VisibleSymbol {
        override val inferredType: XMakeType? = null
    }

    data class BuiltinApi(
        val api: ApiModel
    ) : VisibleSymbol {
        override val inferredType: XMakeType? = null
    }

    data class BuiltinModule(
        val modulePath: ModulePath,
        override val inferredType: XMakeType.Module
    ) : VisibleSymbol
}
