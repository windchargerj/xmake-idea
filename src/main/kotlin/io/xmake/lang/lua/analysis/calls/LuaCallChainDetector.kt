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

        val identifiers = mutableListOf(candidates.first())
        val separators = mutableListOf<String>()
        for (candidate in candidates.drop(1)) {
            val previous = identifiers.last()
            if (candidate.textOffset <= previous.textOffset) continue
            val separator = directMemberSeparator(previous, candidate, functionCall) ?: continue
            identifiers += candidate
            separators += separator
        }
        if (identifiers.size < 2 || identifier !in identifiers) return null

        return LuaCallChain(
            pathSegments = identifiers.map { it.text },
            identifiers = identifiers,
            separators = separators,
            targetIdentifier = identifiers.last()
        )
    }

    /** Ignore the contents of balanced arguments and indices when looking for a single separator. */
    internal fun directMemberSeparator(
        left: LuaIdentifier,
        right: LuaIdentifier,
        scope: LuaFunctionCall
    ): String? {
        var leaf = LuaPsiVisibleLeaves.nextWithin(left, scope)
        var separator: String? = null
        val expectedClosers = mutableListOf<Char>()

        while (leaf != null && leaf != right) {
            val text = leaf.text
            when {
                CLOSERS.containsKey(text) -> expectedClosers += CLOSERS.getValue(text)
                text.length == 1 && text[0] in ")]}" -> if (expectedClosers.removeLastOrNull() != text[0]) return null
                expectedClosers.isNotEmpty() -> Unit
                text == "." || text == ":" -> if (separator != null) return null else separator = text
                else -> return null
            }
            leaf = LuaPsiVisibleLeaves.nextWithin(leaf, scope)
        }

        return separator.takeIf { leaf == right && expectedClosers.isEmpty() }
    }
}

internal val LuaIdentifier.isNestedCallQualifier: Boolean
    get() {
        val chain = LuaCallChainDetector.resolve(this) ?: return false
        return chain.targetIdentifier !== this
    }
