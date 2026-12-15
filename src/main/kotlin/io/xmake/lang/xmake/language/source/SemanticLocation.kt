package io.xmake.lang.xmake.language.source

data class SemanticLocation(
    val fileIdentity: FileIdentity,
    val offset: Int,
    val rangeStartOffset: Int? = null,
    val rangeEndOffset: Int? = null
) {

    init {
        require(offset >= 0) { "offset must be non-negative" }
        require((rangeStartOffset == null) == (rangeEndOffset == null)) {
            "rangeStartOffset and rangeEndOffset must be both set or both absent"
        }
        rangeStartOffset?.let { start ->
            val end = rangeEndOffset ?: error("rangeEndOffset must be set when rangeStartOffset is set")
            require(start >= 0) { "rangeStartOffset must be non-negative" }
            require(end >= 0) { "rangeEndOffset must be non-negative" }
            require(end >= start) { "rangeEndOffset must be greater than or equal to rangeStartOffset" }
            require(offset in start..end) { "range must contain offset" }
        }
    }

    /** The span from [rangeStartOffset] to [rangeEndOffset], null when there is no range. */
    val rangeSpan: TextSpan?
        get() = rangeStartOffset?.let { start -> TextSpan(start, rangeEndOffset ?: return null) }
}
