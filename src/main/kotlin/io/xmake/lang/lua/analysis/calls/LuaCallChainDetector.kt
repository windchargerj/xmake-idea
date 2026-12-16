package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier

internal data class LuaCallChain(
    val pathSegments: List<String>,
    val identifiers: List<LuaIdentifier>,
    val separators: List<String>,
    val targetIdentifier: LuaIdentifier
)

internal object LuaCallChainDetector {

    fun resolve(identifier: LuaIdentifier): LuaCallChain? {
        val functionCall = identifier.parent as? LuaFunctionCall ?: return null
        if (functionCall.firstArgumentList == null) return null
        val candidates = PsiTreeUtil.getChildrenOfTypeAsList(functionCall, LuaIdentifier::class.java)
        if (candidates.size < 2) return null

        val identifiers = mutableListOf(candidates.first())
        val separators = mutableListOf<String>()
        for (candidate in candidates.drop(1)) {
            val previous = identifiers.last()
            val separator = directMemberSeparator(previous, candidate, functionCall) ?: break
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

    /** Only argument groups and indices can intervene before the next member separator. */
    internal fun directMemberSeparator(
        left: LuaIdentifier,
        right: LuaIdentifier,
        scope: LuaFunctionCall
    ): String? {
        if (left.parent !== scope || right.parent !== scope) return null
        var next = PsiTreeUtil.skipWhitespacesAndCommentsForward(left)
        while (next != null) {
            when {
                next is LuaArgs -> Unit
                next.text == "[" -> {
                    val index = PsiTreeUtil.skipWhitespacesAndCommentsForward(next) as? LuaExpression ?: return null
                    next = PsiTreeUtil.skipWhitespacesAndCommentsForward(index) ?: return null
                    if (next.text != "]") return null
                }
                next.text == "." || next.text == ":" ->
                    return next.text.takeIf { PsiTreeUtil.skipWhitespacesAndCommentsForward(next) === right }
                else -> return null
            }
            next = PsiTreeUtil.skipWhitespacesAndCommentsForward(next)
        }
        return null
    }
}
