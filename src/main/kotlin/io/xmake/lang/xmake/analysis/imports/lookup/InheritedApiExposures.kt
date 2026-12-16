package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.catalog.api.ApiModel

/**
 * Ordered inherited API candidates for a visible unqualified API name.
 *
 * `primary` is the first inherited exposure, matching Xmake's `table.inherit2` first inherited
 * function wins behavior.
 * `shadowed` keeps later exposures that point at the same API as `primary`.
 * `conflicts` keeps later exposures for the same name that point at different APIs.
 */
data class InheritedApiExposures(
    val primary: ApiModel,
    val shadowed: List<ApiModel> = emptyList(),
    val conflicts: List<ApiModel> = emptyList()
)

internal fun inheritedApiExposuresByName(
    bindings: List<ResolvedImportBinding>
): Map<String, InheritedApiExposures> =
    bindings.asSequence()
        .filter { it.binding.inheritsApis }
        .flatMap { it.exports.apis }
        .groupBy { it.name }
        .mapValues { (_, candidates) ->
            // Xmake's table.inherit2 keeps the first function for each name.
            val primary = candidates.first()
            val (shadowed, conflicts) = candidates.drop(1).partition { it.fullName == primary.fullName }
            InheritedApiExposures(primary, shadowed, conflicts)
        }
