package io.xmake.lang.xmake.analysis.resolution

import io.xmake.lang.xmake.catalog.api.ApiModel

/**
 * Result of resolving an identifier or qualified selector to an API entry.
 */
sealed class ApiResolutionResult {
    data class Resolved(val api: ApiModel) : ApiResolutionResult()
    data object NotFound : ApiResolutionResult()
}
