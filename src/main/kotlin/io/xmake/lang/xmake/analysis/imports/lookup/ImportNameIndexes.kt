package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.catalog.api.ApiModel

// A later import rebinds a receiver (including _super). Lua captures belong to their initializer.
internal fun receiverBindingsByName(bindings: List<ResolvedImportBinding>): Map<String, ResolvedImportBinding> =
    buildMap {
        for (resolved in bindings) {
            val name = resolved.binding.receiverName ?: continue
            put(name, resolved)
        }
    }

// Xmake's table.inherit2 keeps the first function for each name, even when _super changes.
internal fun inheritedApisByName(bindings: List<ResolvedImportBinding>): Map<String, ApiModel> = buildMap {
    for ((binding, exports) in bindings) {
        if (!binding.inheritsApis) continue
        for (api in exports.apis) putIfAbsent(api.name, api)
    }
}
