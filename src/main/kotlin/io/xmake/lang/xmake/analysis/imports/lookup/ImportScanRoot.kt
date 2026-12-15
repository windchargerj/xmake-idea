package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.language.source.SemanticLocation

/** The root of an import scan, a piece of the description file the imports of a place are read
 *  from, and the key the per-file lookup cache addresses it by. */

data class ImportScanRoot(
    val id: String,
    val location: SemanticLocation,
    val isFileRoot: Boolean = false,
) {
    val rangeStartOffset: Int?
        get() = location.rangeStartOffset

    val rangeEndOffset: Int?
        get() = location.rangeEndOffset

    init {
        require(id.isNotBlank()) { "id must not be blank" }
    }
}

internal data class ImportScanRootKey(
    val startOffset: Int,
    val endOffset: Int,
    val isFileRoot: Boolean
) {
    fun contains(offset: Int): Boolean =
        offset in startOffset..endOffset

    companion object {
        fun from(root: ImportScanRoot): ImportScanRootKey =
            ImportScanRootKey(
                startOffset = requireNotNull(root.rangeStartOffset),
                endOffset = requireNotNull(root.rangeEndOffset),
                isFileRoot = root.isFileRoot
            )
    }
}
