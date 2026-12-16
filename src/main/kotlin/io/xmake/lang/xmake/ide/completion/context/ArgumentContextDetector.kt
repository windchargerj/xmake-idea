package io.xmake.lang.xmake.ide.completion.context

import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.xmake.analysis.arguments.ApiParameter
import io.xmake.lang.xmake.analysis.arguments.ApiSignatures
import io.xmake.lang.xmake.analysis.arguments.ArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.ArgumentRole
import io.xmake.lang.xmake.analysis.arguments.ArgumentRoles
import io.xmake.lang.xmake.analysis.arguments.DocumentedSignatures
import io.xmake.lang.xmake.analysis.arguments.UnqualifiedCall
import io.xmake.lang.xmake.analysis.arguments.instanceScopeName
import io.xmake.lang.xmake.analysis.arguments.lookupUnqualifiedCall
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.ScopeTable
import io.xmake.lang.xmake.analysis.scopes.TableFields
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.description.scope.ScopeTableKeys
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.ide.completion.site.CompletionSite

/** Read the call and its replacement prefix from the original PSI, without the dummy identifier. */
internal class ArgumentContextDetector(private val site: CompletionSite) {
    private val project = site.project
    private val file = site.originalFile
    private val offset = site.offset
    private val leaf = LuaPsiVisibleLeaves.atOffset(file, offset)
    private val argumentToken by lazy(LazyThreadSafetyMode.NONE) {
        leaf?.let { ArgumentTokenAtCaret.resolve(file, offset, it) }
    }
    private val valuePosition by lazy(LazyThreadSafetyMode.NONE) {
        argumentToken?.let { argumentPositionAt(it.node, offset) }
    }

    // A table with no keyed fields can offer both option keys and array values for the same call.
    private val valueCall by lazy(LazyThreadSafetyMode.NONE) {
        val call = valuePosition?.args?.parent as? LuaFunctionCall ?: return@lazy null
        val requiresDirectCall = when (call.calleeName) {
            "import", "inherit", "add_imports" -> true
            else -> false
        }
        call.lookupUnqualifiedCall(forCompletion = true, requireDirectCall = requiresDirectCall)
    }

    private val runtime by lazy(LazyThreadSafetyMode.NONE) { ArgumentCatalog.runtimeArguments(project) }

    fun detect(): CompletionContext? {
        if (leaf == null) return null
        val scope = ScopeTable.forCompletion(leaf, offset)
        if (scope != null) scopeTableContext(scope)?.let { return it }

        val fields = scope?.fields ?: TableFields.around(leaf)
        if (fields != null) optionTableContext(fields)?.let { return it }
        return argumentValue()
    }

    private fun argumentValue(): CompletionContext.ArgumentValue? {
        val token = argumentToken ?: return null
        val position = valuePosition ?: return null
        InstancePropertyCall.at(position.args)?.let { shape ->
            return instanceArgument(shape, token, position)
        }

        val candidate = valueCall ?: return null
        val apiType = when (candidate) {
            is UnqualifiedCall.Resolved -> candidate.api.xmakeApiType
            is UnqualifiedCall.DocumentationOnly -> null
        }
        return token.apiArgument(candidate.name, position.ordinal, candidate.scopeName, apiType)
    }

    // target:set("kind", value) names the property first, then takes the arguments of set_kind(value).
    private fun instanceArgument(
        shape: InstancePropertyCall,
        token: ArgumentTokenAtCaret,
        position: ArgumentPosition,
    ): CompletionContext.ArgumentValue? {
        val action = shape.action
        val scopeName = shape.instanceScopeName(site.completionView) ?: return null

        if (position.ordinal == 0) {
            return CompletionContext.ArgumentValue(
                role = ArgumentRole.INSTANCE_PROPERTIES,
                prefix = token.prefix,
                calleeName = "$scopeName.$action",
                ordinal = 0,
                token = token.node,
                inStringLiteral = token.literal,
                scopeName = scopeName,
                instanceProperty = InstanceProperty(scopeName, action),
            )
        }

        val apiName = shape.propertyApiName(position.args) ?: return null
        val apiType = runtime?.scopeApiType(scopeName, apiName)
        return token.apiArgument(apiName, position.ordinal - 1, scopeName, apiType)
    }

    private fun ArgumentTokenAtCaret.apiArgument(
        apiName: String,
        ordinal: Int,
        scopeName: String?,
        apiType: String?,
    ): CompletionContext.ArgumentValue? {
        fun value(role: ArgumentRole, values: EnumValues? = null) = CompletionContext.ArgumentValue(
            role = role,
            enumValues = values,
            prefix = prefix,
            calleeName = apiName,
            ordinal = ordinal,
            token = node,
            inStringLiteral = literal,
            scopeName = scopeName,
        )

        when (val registered = ArgumentRoles.roleAt(apiName, ordinal, scopeName)) {
            // A registered enum owns the slot even if its values are unavailable.
            ArgumentRole.ENUM_VALUES -> return value(registered, enumValuesOf(apiName, ordinal, scopeName))
            ArgumentRole.NONE -> Unit
            else -> return value(registered)
        }

        if (apiType == "paths") return value(ArgumentRole.FILE_PATH)
        val parameters = ApiSignatures.parameters(apiName, scopeName, apiType)
        val parameter = parameters?.let { ApiSignatures.parameterAt(it, ordinal) }
        parameter?.let(::roleForType)?.let { return value(it) }

        val values = enumValuesOf(apiName, ordinal, scopeName) ?: return null
        return value(ArgumentRole.ENUM_VALUES, values)
    }

    private fun enumValuesOf(
        apiName: String,
        ordinal: Int,
        scopeName: String?,
    ): EnumValues? {
        val property = ArgumentRoles.propertyOf(apiName)
        val runtimeValues = property?.let { runtime?.valuesFor(scopeName, it) }
        val documented = ApiSignatures.propertyValues(apiName, scopeName, ordinal, runtime?.xmakeVersion)
        val values = runtimeValues ?: documented?.values ?: return null
        return EnumValues(values, documented?.parameter ?: property)
    }

    private fun roleForType(parameter: ApiParameter): ArgumentRole? = when {
        parameter.type == "boolean" -> ArgumentRole.BOOLEAN_VALUE
        parameter.isCallback -> ArgumentRole.FUNCTION_VALUE
        else -> null
    }

    private fun scopeTableContext(scopeTable: ScopeTable): CompletionContext? {
        val fields = scopeTable.fields
        val apis = project.xmakeAnalysis.catalog
            .availableTopLevelCallables(ApiLookupView.configuration(scopeTable.scopeKind))
        val field = when (val slot = fields.slotAt(offset)) {
            is TableFields.Slot.Key ->
                return CompletionContext.ScopeTableKey(scopeTable, fields.keysExcept(slot.typed), apis)
            is TableFields.Slot.Value -> slot.field
        }

        val apiNames = apis.mapTo(hashSetOf()) { it.name }
        val apiName = ScopeTableKeys.apiForTableKey(fields.keyOf(field).name, apiNames) ?: return null
        val token = argumentToken ?: return null
        val value = field.children.last { it is LuaExpression }
        if (value.text.trim() != token.node.text) return null
        val scopeName = scopeTable.scopeKind.toDescriptionKeyword()
        return token.apiArgument(apiName, 0, scopeName, runtime?.scopeApiType(scopeName, apiName))
    }

    private fun optionTableContext(fields: TableFields): CompletionContext? {
        val argument = fields.callArgument() ?: return null
        val (calleeName, scopeName) = optionTableApi(argument) ?: return null
        val options = DocumentedSignatures.optionsFor(calleeName, scopeName, runtime?.xmakeVersion)
        if (options.isEmpty()) return null
        val token = argumentToken
        return when (val slot = fields.slotAt(offset)) {
            is TableFields.Slot.Key -> {
                // Until a keyed field appears the table may be an array. Strings can only be values.
                if (token?.literal == true) return null
                CompletionContext.OptionTableKey(
                    calleeName = calleeName,
                    scopeName = scopeName,
                    written = fields.keysExcept(slot.typed),
                    options = options,
                    arrayValue = argumentValue(),
                )
            }

            is TableFields.Slot.Value -> {
                val key = fields.keyOf(slot.field).name
                val option = options.firstOrNull { it.name == key } ?: return null
                val role = roleForType(ApiParameter(option.name, option.type)) ?: return null
                CompletionContext.ArgumentValue(
                    role = role,
                    prefix = token?.prefix.orEmpty(),
                    calleeName = calleeName,
                    ordinal = 0,
                    token = token?.node ?: slot.field,
                    inStringLiteral = token?.literal == true,
                    scopeName = scopeName,
                )
            }
        }
    }

    private fun optionTableApi(argument: TableFields.Argument): Pair<String, String?>? {
        val instance = InstancePropertyCall.at(argument.args)
        if (instance == null) {
            val candidate = if (argument.args === valuePosition?.args) {
                valueCall
            } else {
                argument.call.lookupUnqualifiedCall(forCompletion = true)
            }
            return candidate?.let { it.name to it.scopeName }
        }

        val name = instance.propertyApiName(argument.args) ?: return null
        val scope = instance.instanceScopeName(site.completionView) ?: return null
        val scopeApis = runtime?.scopeApis
        if (scopeApis != null && "$scope.$name" !in scopeApis) return null
        return name to scope
    }
}
