package io.xmake.lang.xmake.analysis.calls

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals

/** A property accessor written with a simple receiver, such as `target:set("kind", value)`.
 *  The caller still has to establish the receiver's type. */
internal data class InstancePropertyCall(val receiver: LuaIdentifier, val action: String) {
    fun propertyApiName(args: LuaArgs): String? {
        val firstArgument = args.arguments.firstOrNull() ?: return null
        val property = LuaStaticStringLiterals.exactUnescapedStaticContentText(firstArgument) ?: return null
        return "${action}_$property"
    }

    companion object {
        private val actions = setOf("set", "add", "get", "del", "remove")

        fun at(args: LuaArgs): InstancePropertyCall? {
            val method = PsiTreeUtil.prevVisibleLeaf(args) as? LuaIdentifier ?: return null
            if (method.name !in actions) return null
            val colon = PsiTreeUtil.prevVisibleLeaf(method)?.takeIf { it.text == ":" } ?: return null
            val receiver = PsiTreeUtil.prevVisibleLeaf(colon) as? LuaIdentifier ?: return null
            return when (PsiTreeUtil.prevVisibleLeaf(receiver)?.text) {
                ".", ":" -> null
                else -> InstancePropertyCall(receiver, method.name)
            }
        }
    }
}
