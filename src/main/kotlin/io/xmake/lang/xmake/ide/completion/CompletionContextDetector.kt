package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemantic
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemanticRegistry
import io.xmake.lang.xmake.analysis.arguments.XMakeApiCallResolution
import io.xmake.lang.xmake.analysis.arguments.XMakeApiParameter
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.analysis.arguments.XMakeArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsSignatures
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.context.ScopeTable
import io.xmake.lang.xmake.analysis.context.TableFields
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.script.imports.PsiScriptImportCallParser
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.description.scope.ScopeTableKeys
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.ide.completion.context.ArgumentPosition
import io.xmake.lang.xmake.ide.completion.context.ArgumentTokenAtCaret
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.context.CompletionSyntaxContext
import io.xmake.lang.xmake.ide.completion.context.EnumValues
import io.xmake.lang.xmake.ide.completion.context.InstanceProperty
import io.xmake.lang.xmake.ide.completion.context.argumentPositionAt
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.ide.completion.member.CompletionMemberAccessAnalyzer

object CompletionContextDetector {

    private val LOG = logger<CompletionContextDetector>()

    fun detect(parameters: CompletionParameters): CompletionContext {
        val position = parameters.originalPosition ?: parameters.position
        val project = parameters.editor.project ?: return CompletionContext.Unknown

        LOG.debug("Starting context analysis at offset ${parameters.offset}")

        resolveScopeTableContext(parameters, project)?.let { return it }
        resolveOptionTableContext(parameters, project)?.let { return it }
        resolveArgumentContext(parameters, project)?.let { argumentValue ->
            LOG.debug(
                "Detected argument-value context: semantic=${argumentValue.semantic}, " +
                    "api=${argumentValue.calleeName}, prefix=${argumentValue.prefix}"
            )
            return argumentValue
        }

        val originalFile = completionFileOf(project, parameters.originalFile)
        val lookupView = CompletionLookupContextResolver.inferLookupView(parameters)
        CompletionMemberAccessAnalyzer.detectContext(position, parameters.editor, originalFile, lookupView)?.let { memberAccess ->
            LOG.debug("Detected member access context: receiver=${memberAccess.receiverPath}, kind=${memberAccess.memberCallKind}")
            return memberAccess
        }
        if (CompletionSyntaxContext.hasMemberAccessSyntax(parameters)) {
            LOG.debug("Detected unsupported member access syntax")
            return CompletionContext.Unknown
        }

        LOG.debug("Falling back to identifier context")
        return CompletionContext.Identifier
    }

    // The original file excludes the platform's placeholder from the replacement prefix.
    private fun resolveArgumentContext(
        parameters: CompletionParameters,
        project: Project,
    ): CompletionContext.ArgumentValue? {
        val token = ArgumentTokenAtCaret.resolve(parameters.originalFile, parameters.offset) ?: return null
        val position = argumentPositionAt(token.node, parameters.offset) ?: return null
        InstancePropertyCall.at(position.args)?.let { shape ->
            return resolveInstanceArgument(project, parameters, shape, token, position)
        }

        val call = position.args.parent as? LuaFunctionCall ?: return null
        val calleeName = call.calleeName ?: return null
        val eligible = when (calleeName) {
            "import", "inherit" -> PsiScriptImportCallParser.isImportCall(call)
            "add_imports" -> call.isDirectGlobalCall(setOf("add_imports"))
            else -> true
        }
        if (!eligible) return null

        val apiCall = XMakeApiCallResolution.plainApiCall(call) ?: return null
        return token.apiArgument(
            calleeName,
            position.ordinal,
            apiCall.scopeName,
            XMakeArgumentCatalog.surface(project),
            apiCall.api?.xmakeApiType,
        )
    }

    // target:set("kind", value) names the property first, then takes the arguments of set_kind(value).
    private fun resolveInstanceArgument(
        project: Project,
        parameters: CompletionParameters,
        shape: InstancePropertyCall,
        token: ArgumentTokenAtCaret,
        position: ArgumentPosition,
    ): CompletionContext.ArgumentValue? {
        val action = shape.action
        val scopeName = instanceScopeOf(shape, parameters) ?: return null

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
        val surface = XMakeArgumentCatalog.surface(project)
        val apiType = surface?.scopeApiType(scopeName, apiName)
        return token.apiArgument(apiName, position.ordinal - 1, scopeName, surface, apiType)
    }

    private fun instanceScopeOf(shape: InstancePropertyCall, parameters: CompletionParameters): String? =
        (MemberReceiverTypeInference.receiverType(
            place = shape.receiver,
            receiverName = shape.receiver.name,
            beforeOffset = shape.receiver.textOffset,
            context = CompletionLookupContextResolver.inferLookupView(parameters),
        ) as? XMakeType.Instance)?.instanceType?.value

    private fun ArgumentTokenAtCaret.apiArgument(
        apiName: String,
        ordinal: Int,
        scopeName: String?,
        surface: XMakeArgumentCatalog.Surface?,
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
            ArgumentSemantic.ENUM_VALUES -> return value(registered, enumValuesOf(apiName, ordinal, scopeName, surface))
            ArgumentSemantic.NONE -> Unit
            else -> return value(registered)
        }

        if (apiType == "paths") return value(ArgumentSemantic.FILE_PATH)
        val parameters = XMakeApiSignatures.parameters(apiName, scopeName, apiType)
        val parameter = parameters?.let { XMakeApiSignatures.parameterAt(it, ordinal) }
        parameter?.let(::expectedOf)?.let { return value(it) }

        val values = enumValuesOf(apiName, ordinal, scopeName, surface) ?: return null
        return value(ArgumentSemantic.ENUM_VALUES, values)
    }

    private fun enumValuesOf(
        apiName: String,
        valueOrdinal: Int,
        scopeName: String?,
        surface: XMakeArgumentCatalog.Surface?,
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

    private fun resolveScopeTableContext(parameters: CompletionParameters, project: Project): CompletionContext? {
        val file = parameters.originalFile
        val offset = parameters.offset
        val leaf = LuaPsiVisibleLeaves.atOffset(file, offset) ?: return null
        val scopeTable = ScopeTable.forCompletion(leaf, offset) ?: return null
        val fields = scopeTable.fields
        val apis = project.xmakeApi
            .availableTopLevelCallables(ApiLookupView.configuration(scopeTable.type))
        val field = when (val slot = fields.slotAt(offset)) {
            is TableFields.Slot.Key ->
                return CompletionContext.ScopeTableKey(scopeTable, fields.keysExcept(slot.typed), apis)
            is TableFields.Slot.Value -> slot.field
        }

        val apiName = ScopeTableKeys.apiForTableKey(fields.keyOf(field).name, apis.map { it.name }.toSet()) ?: return null
        val token = ArgumentTokenAtCaret.resolve(file, offset) ?: return null
        val value = field.children.last { it is LuaExpression }
        if (value.text.trim() != token.node.text) return null
        val scopeName = scopeTable.type.toDescriptionKeyword()
        val surface = XMakeArgumentCatalog.surface(project)
        return token.apiArgument(apiName, 0, scopeName, surface, surface?.scopeApiType(scopeName, apiName))
    }

    private fun resolveOptionTableContext(parameters: CompletionParameters, project: Project): CompletionContext? {
        val file = parameters.originalFile
        val offset = parameters.offset
        val leaf = LuaPsiVisibleLeaves.atOffset(file, offset) ?: return null
        val fields = TableFields.around(leaf) ?: return null
        val slot = fields.slotAt(offset)
        val argument = fields.callArgument() ?: return null
        val surface = XMakeArgumentCatalog.surface(project)
        val (calleeName, scopeName) = optionTableApi(argument, parameters, surface) ?: return null
        val options = XMakeDocsSignatures.optionsFor(calleeName, scopeName, surface?.xmakeVersion)
        if (options.isEmpty()) return null
        val token = ArgumentTokenAtCaret.resolve(file, offset)
        return when (slot) {
            is TableFields.Slot.Key -> {
                // Until a keyed field appears the table may be an array. Strings can only be values.
                if (token?.literal == true) return null
                CompletionContext.OptionTableKey(
                    calleeName = calleeName,
                    scopeName = scopeName,
                    written = fields.keysExcept(slot.typed),
                    options = options,
                    values = resolveArgumentContext(parameters, project),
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

    private fun optionTableApi(
        argument: TableFields.Argument,
        parameters: CompletionParameters,
        surface: XMakeArgumentCatalog.Surface?,
    ): Pair<String, String?>? {
        val instance = InstancePropertyCall.at(argument.args)
        if (instance == null) {
            val call = XMakeApiCallResolution.plainApiCall(argument.call) ?: return null
            return call.name to call.scopeName
        }

        val name = instance.propertyApiName(argument.args) ?: return null
        val scope = instanceScopeOf(instance, parameters) ?: return null
        if (surface != null && "$scope.$name" !in surface.scopeApis) return null
        return name to scope
    }
}
