package io.xmake.lang.xmake.analysis.calls

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.lua.psi.shape.LuaFirstIndexShape
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.BodyShape
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.NameArgument

internal object ConfigurationEntryCallParser {
    fun parse(
        functionName: String,
        functionCall: LuaFunctionCall?,
        scopeKinds: Collection<String> = emptyList(),
    ): XMakeConfigurationEntryCall? {
        val entry = DescriptionScopeCallClassifier.classify(functionName, scopeKinds)
            as? DescriptionScopeCall.ConfigurationEntry
            ?: return null
        return parse(entry, functionName, functionCall)
    }

    fun parse(
        entry: DescriptionScopeCall.ConfigurationEntry,
        functionName: String,
        functionCall: LuaFunctionCall?,
    ): XMakeConfigurationEntryCall =
        XMakeConfigurationEntryCall(
            functionName = functionName,
            scopeKind = entry.scopeKind,
            nameArgument = parseNameArgument(functionCall),
            bodyShape = parseBodyShape(functionCall)
        )

    private fun parseNameArgument(functionCall: LuaFunctionCall?): NameArgument =
        when (functionCall?.let { LuaCallArgumentShapes.argumentKind(it, 0) }) {
            LuaCallArgumentKind.STRING ->
                NameArgument.StaticString(
                    LuaCallArgumentShapes.firstStaticStringArgument(functionCall).orEmpty()
                )

            LuaCallArgumentKind.DYNAMIC -> if (functionCall.arguments.first().text == "nil") {
                NameArgument.Invalid
            } else {
                NameArgument.Dynamic
            }

            LuaCallArgumentKind.TABLE,
            LuaCallArgumentKind.FUNCTION ->
                NameArgument.Invalid

            null -> if (functionCall != null && LuaCallArgumentShapes.hasStableArgumentList(functionCall)) {
                NameArgument.Root
            } else {
                NameArgument.Missing
            }
        }

    private fun parseBodyShape(functionCall: LuaFunctionCall?): BodyShape {
        if (functionCall == null || functionCall.arguments.size < 2) {
            return BodyShape.PERSISTENT
        }

        return when (LuaCallArgumentShapes.argumentKind(functionCall, 1)) {
            LuaCallArgumentKind.TABLE -> tableBodyShape(requireNotNull(LuaStaticTableConstructors.table(functionCall.arguments[1])))
            LuaCallArgumentKind.FUNCTION -> BodyShape.FUNCTION
            LuaCallArgumentKind.STRING,
            LuaCallArgumentKind.DYNAMIC,
            null -> BodyShape.DYNAMIC
        }
    }

    fun tableBodyShape(table: LuaTableConstructor): BodyShape =
        when (LuaStaticTableConstructors.firstIndexShape(table)) {
            LuaFirstIndexShape.NIL -> BodyShape.TABLE
            LuaFirstIndexShape.NON_NIL -> BodyShape.ARRAY
            LuaFirstIndexShape.UNKNOWN -> BodyShape.DYNAMIC
        }
}
