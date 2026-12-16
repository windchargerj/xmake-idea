package io.xmake.lang.xmake.analysis.lookup

import io.xmake.lang.xmake.catalog.api.ApiModel

/** Metadata and navigation come from the same lookup. Catalog entries have no source declaration. */
internal data class ResolvedApi(
    val api: ApiModel,
    val declaration: ModuleMemberDeclaration? = null,
)
