package io.xmake.lang.xmake.analysis.facts

import io.xmake.lang.lua.analysis.LuaNameVisibilityResolver
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxAnalyzer
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxKind
import io.xmake.lang.lua.analysis.calls.isEditorRecoveryCallHead
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysis
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysisSource
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification

internal object CallableClassificationAnalyzer {

    fun classify(element: LuaIdentifier): CallAnalysis? {
        when (val callKind = LuaCallSyntaxAnalyzer.classify(element)) {
            LuaCallSyntaxKind.PlainCall ->
                resolveLocalFunctionDeclaration(element)?.let { declaration ->
                    return CallAnalysis(kind = LuaHostIdentifierClassification.FUNCTION_CALL)
                } ?: XMakeCallableClassificationAnalyzer.analyzeDirectCall(element, callKind)?.let { return it }

            LuaCallSyntaxKind.MemberCall ->
                XMakeCallableClassificationAnalyzer.analyzeDirectCall(element, callKind)?.let { return it }

            LuaCallSyntaxKind.None -> Unit
        }

        val localResolution = resolveLocalFunctionDeclaration(element)
        if (localResolution != null && element.isEditorRecoveryCallHead) {
            return CallAnalysis(
                kind = LuaHostIdentifierClassification.FUNCTION_CALL,
                source = CallAnalysisSource.EDITOR_RECOVERY
            )
        }

        return XMakeCallableClassificationAnalyzer.analyzeEditorRecoveryCallHead(element)
    }

    private fun resolveLocalFunctionDeclaration(element: LuaIdentifier): LuaIdentifier? {
        val localResolution = LuaNameVisibilityResolver.resolveLocal(element) as? LuaIdentifier
        return localResolution?.takeIf(LuaIdentifierRoles::isBindableFunctionDeclarationName)
    }
}
