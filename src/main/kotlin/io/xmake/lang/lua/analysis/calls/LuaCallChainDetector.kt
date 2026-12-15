package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves

internal data class LuaCallChain(
    val pathSegments: List<String>,
    val identifiers: List<LuaIdentifier>,
    val separators: List<String>,
    val targetIdentifier: LuaIdentifier
)

internal object LuaCallChainDetector {

    private val CLOSERS = mapOf("(" to ')', "[" to ']', "{" to '}')

    fun resolve(identifier: LuaIdentifier): LuaCallChain? {
        val functionCall = PsiTreeUtil.getParentOfType(identifier, LuaFunctionCall::class.java) ?: return null
        PsiTreeUtil.findChildOfType(functionCall, LuaArgs::class.java) ?: return null

        val candidates = PsiTreeUtil.findChildrenOfType(functionCall, LuaIdentifier::class.java)
            .asSequence()
            .filter { it.parent === functionCall }
            .sortedBy { it.textOffset }
            .toList()

        if (candidates.size < 2 || identifier !in candidates) {
            return null
        }

        val identifiers = buildChainIdentifiers(candidates, functionCall)
        if (identifiers.size < 2 || identifier !in identifiers) {
            return null
        }

        val separators = mutableListOf<String>()
        identifiers.forEachIndexed { index, current ->
            if (index > 0) {
                val previous = identifiers[index - 1]
                val separatorText = directMemberSeparator(previous, current, functionCall) ?: return null
                separators.add(separatorText)
            }
        }

        return LuaCallChain(
            pathSegments = identifiers.map { it.text },
            identifiers = identifiers,
            separators = separators,
            targetIdentifier = identifiers.last()
        )
    }

    /** The `.` or `:` that joins two neighbours of a call chain: nothing but brackets, closed
     *  again, may stand between [left] and [right] inside [scope]. Null when something else
     *  does, or when [right] does not follow [left]. */
    internal fun directMemberSeparator(
        left: LuaIdentifier,
        right: LuaIdentifier,
        scope: LuaFunctionCall
    ): String? {
        var leaf = LuaPsiVisibleLeaves.nextWithin(left, scope)
        var separator: String? = null
        // The closer each open bracket still waits for, the innermost last.
        val open = ArrayList<Char>()

        while (leaf != null && leaf != right) {
            val text = leaf.text
            when {
                CLOSERS.containsKey(text) -> open += CLOSERS.getValue(text)
                text.length == 1 && text[0] in ")]}" -> if (open.removeLastOrNull() != text[0]) return null
                !open.isEmpty() -> Unit
                text == "." || text == ":" -> if (separator != null) return null else separator = text
                else -> return null
            }
            leaf = LuaPsiVisibleLeaves.nextWithin(leaf, scope)
        }

        return separator.takeIf { leaf == right && open.isEmpty() }
    }

    private fun buildChainIdentifiers(
        candidates: List<LuaIdentifier>,
        scope: LuaFunctionCall
    ): List<LuaIdentifier> {
        if (candidates.isEmpty()) {
            return emptyList()
        }

        val chain = mutableListOf(candidates.first())
        var current = candidates.first()

        while (true) {
            val next = candidates.firstOrNull { candidate ->
                candidate.textOffset > current.textOffset &&
                    directMemberSeparator(current, candidate, scope) != null
            } ?: break

            chain += next
            current = next
        }

        return chain
    }
}

internal val LuaIdentifier.isNestedCallQualifier: Boolean
    get() {
        val chain = LuaCallChainDetector.resolve(this) ?: return false
        return chain.targetIdentifier !== this
    }
