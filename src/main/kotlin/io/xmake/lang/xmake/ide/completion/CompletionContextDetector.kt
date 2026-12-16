package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.openapi.project.Project
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemantic
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemanticRegistry
import io.xmake.lang.xmake.analysis.arguments.UnqualifiedCallCandidate
import io.xmake.lang.xmake.analysis.arguments.XMakeApiParameter
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.analysis.arguments.XMakeArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsSignatures
import io.xmake.lang.xmake.analysis.arguments.instanceScopeName
import io.xmake.lang.xmake.analysis.arguments.unqualifiedCallCandidate
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.analysis.context.ScopeTable
import io.xmake.lang.xmake.analysis.context.TableFields
import io.xmake.lang.xmake.analysis.imports.syntax.PsiScriptImportCallParser
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.description.scope.ScopeTableKeys
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.ide.completion.context.ArgumentPosition
import io.xmake.lang.xmake.ide.completion.context.ArgumentTokenAtCaret
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.context.CompletionSyntaxContext
import io.xmake.lang.xmake.ide.completion.context.EnumValues
import io.xmake.lang.xmake.ide.completion.context.InstanceProperty
import io.xmake.lang.xmake.ide.completion.context.argumentPositionAt
import io.xmake.lang.xmake.ide.completion.member.CompletionMemberAccessAnalyzer

object CompletionContextDetector {

    fun detect(parameters: CompletionParameters): CompletionContext =
        detect(CompletionSite(parameters))

    internal fun detect(site: CompletionSite): CompletionContext {
        val parameters = site.parameters
        val project = parameters.editor.project ?: return CompletionContext.Unknown
        CallArguments(site, project).detect()?.let { return it }

        val member = CompletionMemberAccessAnalyzer.detectContext(
            position = site.originalPositionOrCopy,
            typedAccess = site.typedMemberAccess,
            originalFile = site.originalXMakeFile,
            apiContext = site.completionView,
        )
        if (member != null) return member
        if (CompletionSyntaxContext.hasMemberAccessSyntax(parameters)) return CompletionContext.Unknown
        return CompletionContext.Identifier
    }
}

/** Read the call and its replacement prefix from the original PSI, without the dummy identifier. */
private class CallArguments(private val site: CompletionSite, private val project: Project) {
    private val file = site.parameters.originalFile
    private val offset = site.parameters.offset
    private val leaf = LuaPsiVisibleLeaves.atOffset(file, offset)
    private val argumentToken by lazy(LazyThreadSafetyMode.NONE) {
        leaf?.let { ArgumentTokenAtCaret.resolve(file, offset, it) }
    }
    private val surface by lazy(LazyThreadSafetyMode.NONE) { XMakeArgumentCatalog.surface(project) }

    fun detect(): CompletionContext? {
        if (leaf == null) return null
        val scope = ScopeTable.forCompletion(leaf, offset)
        if (scope != null) resolveScopeTableContext(scope)?.let { return it }

        val fields = scope?.fields ?: TableFields.around(leaf)
        if (fields != null) resolveOptionTableContext(fields)?.let { return it }
        return resolveArgumentContext()
    }

    private fun resolveArgumentContext(): CompletionContext.ArgumentValue? {
        val token = argumentToken ?: return null
        val position = argumentPositionAt(token.node, offset) ?: return null
        InstancePropertyCall.at(position.args)?.let { shape ->
            return resolveInstanceArgument(shape, token, position)
        }

        val call = position.args.parent as? LuaFunctionCall ?: return null
        val calleeName = call.calleeName ?: return null
        val eligible = when (calleeName) {
            "import", "inherit" -> PsiScriptImportCallParser.isImportCall(call)
            "add_imports" -> call.isDirectGlobalCall(setOf("add_imports"))
            else -> true
        }
        if (!eligible) return null

        val candidate = call.unqualifiedCallCandidate(unknownCallersFallback = site.completionView) ?: return null
        val apiType = when (candidate) {
            is UnqualifiedCallCandidate.ApiMatch -> candidate.api.xmakeApiType
            is UnqualifiedCallCandidate.DocumentationFallback -> null
        }
        return token.apiArgument(candidate.name, position.ordinal, candidate.scopeName, apiType)
    }

    // target:set("kind", value) names the property first, then takes the arguments of set_kind(value).
    private fun resolveInstanceArgument(
        shape: InstancePropertyCall,
        token: ArgumentTokenAtCaret,
        position: ArgumentPosition,
    ): CompletionContext.ArgumentValue? {
        val action = shape.action
        val scopeName = shape.instanceScopeName(site.completionView) ?: return null

        if (position.ordinal == 0) {
            return CompletionContext.ArgumentValue(
                semantic = ArgumentSemantic.INSTANCE_PROPERTIES,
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
        val apiType = surface?.scopeApiType(scopeName, apiName)
        return token.apiArgument(apiName, position.ordinal - 1, scopeName, apiType)
    }

    private fun ArgumentTokenAtCaret.apiArgument(
        apiName: String,
        ordinal: Int,
        scopeName: String?,
        apiType: String?,
    ): CompletionContext.ArgumentValue? {
        fun value(semantic: ArgumentSemantic, values: EnumValues? = null) = CompletionContext.ArgumentValue(
            semantic = semantic,
            enumValues = values,
            prefix = prefix,
            calleeName = apiName,
            ordinal = ordinal,
            token = node,
            inStringLiteral = literal,
            scopeName = scopeName,
        )

        when (val registered = ArgumentSemanticRegistry.semanticsFor(apiName, ordinal, scopeName)) {
            // A registered enum owns the slot even if its values are unavailable.
            ArgumentSemantic.ENUM_VALUES -> return value(registered, enumValuesOf(apiName, ordinal, scopeName))
            ArgumentSemantic.NONE -> Unit
            else -> return value(registered)
        }

        if (apiType == "paths") return value(ArgumentSemantic.FILE_PATH)
        val parameters = XMakeApiSignatures.parameters(apiName, scopeName, apiType)
        val parameter = parameters?.let { XMakeApiSignatures.parameterAt(it, ordinal) }
        parameter?.let(::expectedOf)?.let { return value(it) }

        val values = enumValuesOf(apiName, ordinal, scopeName) ?: return null
        return value(ArgumentSemantic.ENUM_VALUES, values)
    }

    private fun enumValuesOf(
        apiName: String,
        valueOrdinal: Int,
        scopeName: String?,
    ): EnumValues? {
        val property = ArgumentSemanticRegistry.propertyOf(apiName)
        val runtimeValues = property?.let { surface?.runtimeValuesFor(scopeName, it) }
        val documented = ArgumentSemanticRegistry
            .documentedValuesOf(apiName, scopeName, valueOrdinal, surface?.xmakeVersion)
        val values = runtimeValues ?: documented?.values ?: return null
        return EnumValues(values, documented?.parameter ?: property)
    }

    private fun expectedOf(parameter: XMakeApiParameter): ArgumentSemantic? = when {
        parameter.type == "boolean" -> ArgumentSemantic.BOOLEAN_VALUE
        parameter.isCallback -> ArgumentSemantic.FUNCTION_VALUE
        else -> null
    }

    private fun resolveScopeTableContext(scopeTable: ScopeTable): CompletionContext? {
        val fields = scopeTable.fields
        val apis = project.xmakeApi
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
        return token.apiArgument(apiName, 0, scopeName, surface?.scopeApiType(scopeName, apiName))
    }

    private fun resolveOptionTableContext(fields: TableFields): CompletionContext? {
        val argument = fields.callArgument() ?: return null
        val (calleeName, scopeName) = optionTableApi(argument) ?: return null
        val options = XMakeDocsSignatures.optionsFor(calleeName, scopeName, surface?.xmakeVersion)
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
                    values = resolveArgumentContext(),
                )
            }

            is TableFields.Slot.Value -> {
                val key = fields.keyOf(slot.field).name
                val option = options.firstOrNull { it.name == key } ?: return null
                val semantic = expectedOf(XMakeApiParameter(option.name, option.type)) ?: return null
                CompletionContext.ArgumentValue(
                    semantic = semantic,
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
            val candidate = argument.call.unqualifiedCallCandidate(unknownCallersFallback = site.completionView)
                ?: return null
            return candidate.name to candidate.scopeName
        }

        val name = instance.propertyApiName(argument.args) ?: return null
        val scope = instance.instanceScopeName(site.completionView) ?: return null
        val scopeApis = surface?.scopeApis
        if (scopeApis != null && "$scope.$name" !in scopeApis) return null
        return name to scope
    }
}
