package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall

internal object ConfigurationEntryCallParser {
    fun parse(
        functionName: String,
        functionCall: LuaFunctionCall?,
        scopeKinds: Collection<String> = emptyList(),
    ): XMakeConfigurationEntryCall? {
        val entry = DescriptionScopeCallClassifier.classify(functionName, scopeKinds)
            as? DescriptionScopeCall.ConfigurationEntry
            ?: return null
        return XMakeConfigurationEntryCall(
            functionName = functionName,
            type = entry.type,
            nameArgument = parseNameArgument(functionCall),
            bodyShape = parseBodyShape(functionCall)
        )
    }

    private fun parseNameArgument(functionCall: LuaFunctionCall?): XMakeConfigurationEntryCall.NameArgument =
        when (functionCall?.let { LuaCallArgumentShapes.argumentKind(it, 0) }) {
            LuaCallArgumentKind.STRING ->
                XMakeConfigurationEntryCall.NameArgument.StaticString(
                    LuaCallArgumentShapes.firstStaticStringArgument(functionCall).orEmpty()
                )

            LuaCallArgumentKind.DYNAMIC ->
                XMakeConfigurationEntryCall.NameArgument.Dynamic

            LuaCallArgumentKind.TABLE,
            LuaCallArgumentKind.FUNCTION ->
                XMakeConfigurationEntryCall.NameArgument.Invalid

            null -> XMakeConfigurationEntryCall.NameArgument.Missing
        }

    private fun parseBodyShape(functionCall: LuaFunctionCall?): XMakeConfigurationEntryCall.BodyShape {
        if (functionCall == null || functionCall.arguments.size < 2) {
            return XMakeConfigurationEntryCall.BodyShape.PERSISTENT
        }

        return when (LuaCallArgumentShapes.argumentKind(functionCall, 1)) {
            LuaCallArgumentKind.TABLE -> XMakeConfigurationEntryCall.BodyShape.TABLE
            LuaCallArgumentKind.FUNCTION -> XMakeConfigurationEntryCall.BodyShape.FUNCTION
            LuaCallArgumentKind.STRING,
            LuaCallArgumentKind.DYNAMIC,
            null -> XMakeConfigurationEntryCall.BodyShape.DYNAMIC
        }
    }
}
