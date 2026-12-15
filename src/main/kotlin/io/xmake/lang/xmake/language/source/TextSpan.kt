package io.xmake.lang.xmake.language.source

data class TextSpan(
    val startOffset: Int,
    val endOffset: Int
) {
    init {
        require(startOffset >= 0) { "startOffset must be non-negative" }
        require(endOffset >= startOffset) { "endOffset must be greater than or equal to startOffset" }
    }

    val length: Int
        get() = endOffset - startOffset

    fun contains(offset: Int): Boolean =
        if (length == 0) offset == startOffset else offset in startOffset until endOffset

    /** [contains], except that a span ending where the file ends still holds that end offset. */
    fun containsAt(offset: Int, fileEndOffset: Int): Boolean =
        contains(offset) || (offset == fileEndOffset && endOffset == offset)
}
