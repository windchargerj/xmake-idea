package io.xmake.lang.xmake.analysis.calls

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.lua.psi.shape.LuaFirstIndexShape
import io.xmake.lang.lua.psi.shape.LuaLiteralKind
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.lua.psi.shape.literalKind
import io.xmake.lang.lua.psi.shape.unparenthesized
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.BodyShape
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.NameArgument
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.NameContext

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
        nameContext: NameContext = NameContext.POSSIBLY_NAMESPACED,
    ): XMakeConfigurationEntryCall =
        XMakeConfigurationEntryCall(
            functionName = functionName,
            scopeKind = entry.scopeKind,
            nameArgument = parseNameArgument(functionCall),
            bodyShape = parseBodyShape(functionCall),
            nameContext = nameContext,
        )

    private fun parseNameArgument(call: LuaFunctionCall?): NameArgument {
        val args = call?.firstArgumentList ?: return NameArgument.Incomplete
        // While typing, a literal can be complete before the call is.
        if (args.firstChild?.textMatches("(") == true && args.lastChild?.textMatches(")") != true) {
            return NameArgument.Incomplete
        }
        val first = args.arguments.firstOrNull()
            ?: return if (LuaCallArgumentShapes.hasStableArgumentList(args)) NameArgument.Root else NameArgument.Incomplete
        return when (first.literalKind()) {
            LuaLiteralKind.STRING -> {
                val literal = first.unparenthesized()
                val exact = LuaStaticStringLiterals.exactUnescapedStaticContentText(literal)
                val spelling = exact ?: LuaStaticStringLiterals.contentText(literal) ?: return NameArgument.Dynamic
                NameArgument.StaticString(spelling, exact)
            }
            LuaLiteralKind.NUMBER -> NameArgument.Number
            LuaLiteralKind.BOOLEAN, LuaLiteralKind.NIL, LuaLiteralKind.TABLE, LuaLiteralKind.FUNCTION ->
                NameArgument.Invalid
            LuaLiteralKind.INCOMPLETE -> NameArgument.Incomplete
            LuaLiteralKind.EXPRESSION -> NameArgument.Dynamic
        }
    }

    private fun parseBodyShape(functionCall: LuaFunctionCall?): BodyShape {
        val body = functionCall?.arguments?.getOrNull(1) ?: return BodyShape.PERSISTENT
        return when (body.literalKind()) {
            LuaLiteralKind.TABLE -> tableBodyShape(requireNotNull(LuaStaticTableConstructors.table(body)))
            LuaLiteralKind.FUNCTION -> BodyShape.FUNCTION
            else -> BodyShape.DYNAMIC
        }
    }

    fun tableBodyShape(table: LuaTableConstructor): BodyShape =
        when (LuaStaticTableConstructors.firstIndexShape(table)) {
            LuaFirstIndexShape.NIL -> BodyShape.TABLE
            LuaFirstIndexShape.NON_NIL -> BodyShape.ARRAY
            LuaFirstIndexShape.UNKNOWN -> BodyShape.DYNAMIC
        }
}
