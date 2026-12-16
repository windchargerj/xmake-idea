package io.xmake.lang.xmake.ide.completion.context

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.xmake.analysis.arguments.ApiParameter
import io.xmake.lang.xmake.analysis.arguments.ArgumentCall
import io.xmake.lang.xmake.analysis.arguments.ArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.ArgumentRole
import io.xmake.lang.xmake.analysis.arguments.ArgumentRoles
import io.xmake.lang.xmake.analysis.arguments.firstInvocation
import io.xmake.lang.xmake.analysis.arguments.resolveArgumentCallForCompletion
import io.xmake.lang.xmake.analysis.calls.declaredNameValues
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.ScopeTable
import io.xmake.lang.xmake.analysis.scopes.TableFields
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.description.scope.ScopeTableKeys
import io.xmake.lang.xmake.description.scope.XMakeDeclaredNameArguments
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.ide.completion.site.CompletionSite

/** Read the call and its replacement prefix from the original PSI, without the dummy identifier. */
internal class ArgumentContextDetector(private val site: CompletionSite) {
    private val offset = site.offset
    private val runtime by lazy(LazyThreadSafetyMode.NONE) { ArgumentCatalog.runtimeArguments(site.project) }

    fun detect(): CompletionContext? {
        val file = site.originalFile
        val leaf = LuaPsiVisibleLeaves.atOffset(file, offset) ?: return null
        val token = ArgumentTokenAtCaret.resolve(file, offset, leaf)
        // A callback starts a new body. A call inside a field also owns its own arguments.
        val args = PsiTreeUtil.getParentOfType(
            token?.node ?: leaf, LuaArgs::class.java, false, LuaFunctionBody::class.java,
        ) ?: return null
        val fields = TableFields.around(leaf)
        val table = fields?.callArgument()
        // In a mixed table, only the positional strings are names.
        if (fields != null && token?.literal == true && args.calledFunction?.name in XMakeDeclaredNameArguments.apis) {
            val call = args.resolveArgumentCallForCompletion { site.completionView } ?: return null
            if (args.declaredNameValues().any { it.textRange == token.node.textRange }) {
                return argumentValue(call, token, args.ordinalAt(token.node, offset))
            }
            if (table?.args !== args) return null
            return optionTableContext(fields, call, token, arrayValue = null)
        }

        if (fields != null && table != null && table.args === args) {
            if (table.position == 1 && args.firstInvocation != null) {
                val scope = ScopeTable.forCompletion(leaf, offset)
                if (scope != null) return scopeTableContext(scope, token)
            }

            val call = args.resolveArgumentCallForCompletion { site.completionView } ?: return null
            val arrayValue = if (token != null && fields.keyedFields.isEmpty()) {
                argumentValue(call, token, table.position)
            } else null
            if (arrayValue != null && token?.literal == true) return arrayValue
            return optionTableContext(fields, call, token, arrayValue) ?: arrayValue
        }

        if (token == null) return null
        // A table nested inside a keyed field is not an array argument of the outer call.
        val field = if (fields == null) null else TableFields.fieldAround(token.node)
        if (field != null && PsiTreeUtil.isAncestor(args, field, false)) return null
        val call = args.resolveArgumentCallForCompletion { site.completionView } ?: return null
        return argumentValue(call, token, args.ordinalAt(token.node, offset))
    }

    private fun argumentValue(
        call: ArgumentCall,
        token: ArgumentTokenAtCaret,
        ordinal: Int,
    ): CompletionContext.ArgumentValue? = when (call) {
        is ArgumentCall.Named -> token.apiArgument(call.name, ordinal, call.scopeName, call.api?.xmakeApiType)
        is ArgumentCall.Property -> {
            val scope = call.scopeName
            if (ordinal == 0) {
                CompletionContext.ArgumentValue(
                    role = ArgumentRole.INSTANCE_PROPERTIES,
                    prefix = token.prefix,
                    calleeName = "$scope.${call.action}",
                    ordinal = 0,
                    token = token.node,
                    inStringLiteral = token.literal,
                    scopeName = scope,
                    instanceProperty = InstanceProperty(scope, call.action),
                )
            } else {
                call.name?.let { token.apiArgument(it, ordinal - 1, scope, runtime?.scopeApiType(scope, it)) }
            }
        }
    }

    private fun ArgumentTokenAtCaret.apiArgument(
        name: String,
        ordinal: Int,
        scope: String?,
        apiType: String?,
    ): CompletionContext.ArgumentValue? {
        val expected = ArgumentRoles.resolve(name, ordinal, scope, apiType, runtime) ?: return null
        return CompletionContext.ArgumentValue(
            role = expected.role,
            enumValues = expected.choices,
            prefix = prefix,
            calleeName = name,
            ordinal = ordinal,
            token = node,
            inStringLiteral = literal,
            scopeName = scope,
        )
    }

    private fun scopeTableContext(table: ScopeTable, token: ArgumentTokenAtCaret?): CompletionContext? {
        val fields = table.fields
        val apis = site.project.xmakeAnalysis.catalog.availableTopLevelCallables(ApiLookupView.configuration(table.scopeKind))
        val field = when (val slot = fields.slotAt(offset)) {
            is TableFields.Slot.Key -> return CompletionContext.ScopeTableKey(table, fields.keysExcept(slot.typed), apis)
            is TableFields.Slot.Value -> slot.field
        }

        if (token == null) return null
        val value = field.children.lastOrNull { it is LuaExpression } ?: return null
        if (value.text.trim() != token.node.text) return null
        val name = ScopeTableKeys.apiForTableKey(fields.keyOf(field).name, apis.mapTo(hashSetOf()) { it.name }) ?: return null
        val scope = table.scopeKind.toDescriptionKeyword()
        return token.apiArgument(name, 0, scope, runtime?.scopeApiType(scope, name))
    }

    private fun optionTableContext(
        fields: TableFields,
        call: ArgumentCall,
        token: ArgumentTokenAtCaret?,
        arrayValue: CompletionContext.ArgumentValue?,
    ): CompletionContext? {
        val name = call.name ?: return null
        val scope = call.scopeName
        val options = call.options(runtime)
        if (options.isEmpty()) return null
        return when (val slot = fields.slotAt(offset)) {
            is TableFields.Slot.Key -> {
                if (token?.literal == true) return null
                CompletionContext.OptionTableKey(name, scope, fields.keysExcept(slot.typed), options, arrayValue)
            }
            is TableFields.Slot.Value -> {
                val key = fields.keyOf(slot.field).name
                val option = options.firstOrNull { it.name == key } ?: return null
                val role = ApiParameter(option.name, option.type).keywordRole ?: return null
                CompletionContext.ArgumentValue(
                    role = role,
                    prefix = token?.prefix.orEmpty(),
                    calleeName = name,
                    ordinal = 0,
                    token = token?.node ?: slot.field,
                    inStringLiteral = token?.literal == true,
                    scopeName = scope,
                )
            }
        }
    }
}
