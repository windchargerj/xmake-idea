package io.xmake.lang.xmake.script.modules

/** Where a qualified name is cut: at its first or last dot, or at its colon. What stands
 *  before the separator is null where there is none worth naming. */
fun String.splitByDot(): Pair<String?, String> = splitAt(indexOf('.'))

fun String.splitByLastDot(): Pair<String?, String> = splitAt(lastIndexOf('.'))

fun String.splitByColon(): Pair<String?, String> = splitAt(indexOf(':'))

private fun String.splitAt(index: Int): Pair<String?, String> =
    if (index > 0) substring(0, index) to substring(index + 1) else null to this
