package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall

/** A scope given as a table, `option("fast", {showmenu = true})`. xmake reads every key as one
 *  API of the scope and stops on a key no API answers to (`interpreter:api_register_scope`). */
data class ScopeTable(
    val type: ConfigurationDomainType,
    val name: String?,
    val fields: TableFields,
) {
    companion object {
        /** The scope table [element] is written in; the table around it has to be the body of
         *  the scope itself, not one nested in it. */
        fun at(element: PsiElement): ScopeTable? {
            val fields = TableFields.around(element) ?: return null
            val argument = fields.callArgument() ?: return null
            if (argument.position != 1 || PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(argument.call)) {
                return null
            }
            val calleeName = argument.call.calleeName ?: return null
            val entry = ConfigurationEntryCallParser.parse(
                calleeName,
                argument.call,
                projectScopeKinds(element.project),
            ) ?: return null
            if (entry.bodyShape != XMakeConfigurationEntryCall.BodyShape.TABLE) return null
            val name = (entry.nameArgument as? XMakeConfigurationEntryCall.NameArgument.StaticString)?.value
            return ScopeTable(entry.type, name, fields)
        }

        /** The scope table [identifier] is a key of. */
        fun keyAt(identifier: LuaIdentifier): ScopeTable? =
            at(identifier)?.takeIf { it.fields.isKey(identifier) }
    }
}
