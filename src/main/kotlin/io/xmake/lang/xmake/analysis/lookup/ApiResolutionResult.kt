package io.xmake.lang.xmake.analysis.lookup

import io.xmake.lang.xmake.catalog.api.ApiModel

/**
 * Result of resolving an identifier or qualified selector to an API entry.
 */
sealed class ApiResolutionResult {
    data class Resolved(
        val api: ApiModel,
        val declaration: ModuleMemberDeclaration? = null,
    ) : ApiResolutionResult()
    data object NotFound : ApiResolutionResult()
}
