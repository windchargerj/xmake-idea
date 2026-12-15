package io.xmake.lang.xmake.analysis.resolution

enum class MemberAccess {
    DOT,
    COLON,
    UNKNOWN
}

internal fun String.toMemberAccess(): MemberAccess =
    when (this) {
        "." -> MemberAccess.DOT
        ":" -> MemberAccess.COLON
        else -> MemberAccess.UNKNOWN
    }
