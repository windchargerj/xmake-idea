package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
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
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.analysis.context.ApiLookupView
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
import io.xmake.lang.xmake.ide.completion.context.argumentPositionAt
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.ide.completion.member.CompletionMemberAccessAnalyzer

object CompletionContextDetector {

    private val LOG = logger<CompletionContextDetector>()

    /** What an argument is, with the enumerated values it takes when it takes any. */
    private data class ArgumentAnswer(
        val semantic: ArgumentSemantic,
        val enumValues: EnumValues? = null
    )

    /** Read from the file without the completion placeholder, so the prefix is
     *  exactly the typed text the platform replaces when a candidate is chosen. */
    private fun resolveStringArgumentContext(
        parameters: CompletionParameters,
    ): CompletionContext.ArgumentValue? {
        val token = ArgumentTokenAtCaret.resolve(parameters.originalFile, parameters.offset) ?: return null
        val position = argumentPositionAt(token.node, parameters.offset) ?: return null
        val project = parameters.editor.project ?: return null

        InstancePropertyCall.at(position.args)?.let { shape ->
            return resolveInstanceArgument(project, parameters, shape, token, position)
        }

        // Import-like calls also require the dedicated path-call shape.
        val call = position.args.parent as? LuaFunctionCall ?: return null
        val calleeName = call.calleeName ?: return null
        when (calleeName) {
            "import", "inherit" -> if (!PsiScriptImportCallParser.isImportCall(call)) return null
            "add_imports" -> if (!PsiPlainXMakeCallEligibility.isEligiblePlainXMakeCall(
                    call,
                    setOf("add_imports"),
                )
            ) {
                return null
            }

            else -> Unit
        }

        val apiCall = XMakeApiCallResolution.plainApiCall(call) ?: return null
        val surface = XMakeArgumentCatalog.surface(project)
        val answer = argumentAnswer(calleeName, position.ordinal, apiCall.scopeName, surface, apiCall.api?.xmakeApiType)
            ?: return null

        return CompletionContext.ArgumentValue(
            semantic = answer.semantic,
            enumValues = answer.enumValues,
            prefix = token.prefix,
            calleeName = calleeName,
            ordinal = position.ordinal,
            token = token.node,
            inStringLiteral = token.literal,
            scopeName = apiCall.scopeName,
        )
    }

    /** `receiver:method("arg0"<caret>)` completes the instance's properties in
     *  argument 0 and the property's values afterward, mirroring how xmake
     *  implements `set_kind(v)` as `instance:set("kind", v)`. */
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
                instanceScope = scopeName,
                instanceAction = action,
            )
        }

        val apiName = shape.propertyApiName(position.args) ?: return null
        val surface = XMakeArgumentCatalog.surface(project)
        val answer = argumentAnswer(apiName, position.ordinal - 1, scopeName, surface, surface?.scopeApiType(scopeName, apiName))
            ?: return null
        return CompletionContext.ArgumentValue(
            semantic = answer.semantic,
            enumValues = answer.enumValues,
            prefix = token.prefix,
            calleeName = apiName,
            ordinal = position.ordinal - 1,
            token = token.node,
            inStringLiteral = token.literal,
            scopeName = scopeName,
            instanceScope = scopeName,
            instanceAction = action,
        )
    }

    /** The scope of the instance a method call names a property of: `target` for
     *  `target:add("files", ...)`; null when the receiver is no instance the IDE knows. */
    private fun instanceScopeOf(shape: InstancePropertyCall, parameters: CompletionParameters): String? =
        (MemberReceiverTypeInference.receiverType(
            place = shape.receiver,
            receiverName = shape.receiver.name,
            beforeOffset = shape.receiver.textOffset,
            context = CompletionLookupContextResolver.inferLookupView(parameters),
        ) as? XMakeType.Instance)?.instanceType?.value

    /** What the argument is and, when it takes enumerated values, which: resolved once,
     *  carried on the context for the completion to offer. Null when nothing is known. */
    private fun argumentAnswer(
        apiName: String,
        valueOrdinal: Int,
        scopeName: String?,
        surface: XMakeArgumentCatalog.Surface?,
        apiType: String?,
    ): ArgumentAnswer? {
        val registered = ArgumentSemanticRegistry.semanticsFor(apiName, valueOrdinal, scopeName)
            .takeIf { it != ArgumentSemantic.NONE }
        if (registered != null) {
            if (registered != ArgumentSemantic.ENUM_VALUES) return ArgumentAnswer(registered)
            return ArgumentAnswer(registered, enumValuesOf(apiName, valueOrdinal, scopeName, surface))
        }
        if (apiType == "paths") return ArgumentAnswer(ArgumentSemantic.FILE_PATH)
        XMakeApiSignatures.parameters(apiName, scopeName, apiType)
            ?.let { XMakeApiSignatures.parameterAt(it, valueOrdinal) }
            ?.let(::expectedOf)
            ?.let { return ArgumentAnswer(it) }
        val enumValues = enumValuesOf(apiName, valueOrdinal, scopeName, surface) ?: return null
        return ArgumentAnswer(ArgumentSemantic.ENUM_VALUES, enumValues)
    }

    /** The values an enumerated argument takes: what the running xmake reports for the
     *  property it writes, else what xmake-docs lists; null when neither answers. */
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

    /** What xmake-docs typing makes an argument: a boolean or a callback; null for any other type. */
    private fun expectedOf(parameter: XMakeApiParameter): ArgumentSemantic? = when {
        parameter.type == "boolean" -> ArgumentSemantic.BOOLEAN_VALUE
        parameter.isCallback -> ArgumentSemantic.FUNCTION_VALUE
        else -> null
    }

    /** `option("fast", {showmenu = true})`: a key is completed with the APIs of the scope, and
     *  the value of a key with what the API it stands for accepts. */
    private fun resolveScopeTableContext(parameters: CompletionParameters): CompletionContext? {
        val file = parameters.originalFile
        val offset = parameters.offset
        val leaf = LuaPsiVisibleLeaves.atOffset(file, offset) ?: return null
        val scopeTable = ScopeTable.at(leaf) ?: return null
        val fields = scopeTable.fields
        val project = parameters.editor.project ?: return null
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
        val answer = argumentAnswer(apiName, 0, scopeName, surface, surface?.scopeApiType(scopeName, apiName)) ?: return null
        return CompletionContext.ArgumentValue(
            semantic = answer.semantic,
            enumValues = answer.enumValues,
            prefix = token.prefix,
            calleeName = apiName,
            ordinal = 0,
            token = token.node,
            inStringLiteral = token.literal,
            scopeName = scopeName,
        )
    }

    /** `add_requires("tbox", {optional = true})`: a key of the table is completed with the options
     *  xmake-docs lists for the call, and the value of a boolean or a callback option with the
     *  keywords it is written as (`true`, `false`; `function`). The options belong to the API the
     *  table is an argument of, `add_files` for `target:add("files", pattern, {...})` too.
     *  Until the table has a `key = value` field it could also be an array of the call's argument
     *  (`set_warnings("all", {p`), so the values of the argument are offered next to the keys;
     *  inside a string only they are. */
    private fun resolveOptionTableContext(parameters: CompletionParameters): CompletionContext? {
        val file = parameters.originalFile
        val offset = parameters.offset
        val leaf = LuaPsiVisibleLeaves.atOffset(file, offset) ?: return null
        val fields = TableFields.around(leaf) ?: return null
        val slot = fields.slotAt(offset)
        val argument = fields.callArgument() ?: return null
        val call = argument.call
        val args = argument.args
        val instanceCall = InstancePropertyCall.at(args)
        val project = parameters.editor.project ?: return null
        val surface = XMakeArgumentCatalog.surface(project)
        val (calleeName, scopeName) = if (instanceCall == null) {
            val apiCall = XMakeApiCallResolution.plainApiCall(call) ?: return null
            apiCall.name to apiCall.scopeName
        } else {
            val name = instanceCall.propertyApiName(args) ?: return null
            val scope = instanceScopeOf(instanceCall, parameters) ?: return null
            if (surface != null && "$scope.$name" !in surface.scopeApis) return null
            name to scope
        }
        val options = XMakeDocsSignatures.optionsFor(calleeName, scopeName, surface?.xmakeVersion)
        if (options.isEmpty()) return null
        val token = ArgumentTokenAtCaret.resolve(file, offset)
        return when (slot) {
            is TableFields.Slot.Key -> {
                // Inside a string literal only a value makes sense.
                if (token?.literal == true) return null
                CompletionContext.OptionTableKey(
                    calleeName = calleeName,
                    scopeName = scopeName,
                    written = fields.keysExcept(slot.typed),
                    options = options,
                    values = resolveStringArgumentContext(parameters),
                )
            }

            is TableFields.Slot.Value -> options.firstOrNull { it.name == fields.keyOf(slot.field).name }
                ?.let { XMakeApiParameter(it.name, it.type) }
                ?.let(::expectedOf)
                ?.let { semantic ->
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

    fun detect(parameters: CompletionParameters): CompletionContext {
        val position = parameters.originalPosition ?: parameters.position
        val project = parameters.editor.project ?: return CompletionContext.Unknown

        LOG.debug("Starting context analysis at offset ${parameters.offset}")

        resolveScopeTableContext(parameters)?.let { return it }
        resolveOptionTableContext(parameters)?.let { return it }
        resolveStringArgumentContext(parameters)?.let { argumentValue ->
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

}
