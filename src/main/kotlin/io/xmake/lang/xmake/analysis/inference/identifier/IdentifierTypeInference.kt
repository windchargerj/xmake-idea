package io.xmake.lang.xmake.analysis.inference.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.shape.LuaAssignmentInitializerShapes
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.inference.hooks.VerifiedHookParameterTypeInference
import io.xmake.lang.xmake.analysis.inference.imports.ImportExpressionTypeInference
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType

/**
 * Flow-sensitive type inference for Lua identifiers and expressions in Xmake contexts.
 *
 * This is the shared inference boundary for local variables, call expressions, imported
 * modules, and verified hook callback receivers.
 */
object IdentifierTypeInference {

    fun inferType(
        identifier: LuaIdentifier,
        context: ApiLookupView,
    ): XMakeType? {
        val target = when {
            LuaIdentifierRoles.isLocalVariable(identifier) || LuaIdentifierRoles.isAssignmentTarget(identifier) ->
                VisibleSymbol.Local(identifier, inferredType = null)

            else -> VisibleSymbolResolver.resolve(identifier, context)
                ?: VisibleSymbol.Local(identifier, inferredType = null)
        }
        return inferFromVisibleSymbol(target, context, mutableSetOf())
    }

    private fun inferFromVisibleSymbol(
        visibleSymbol: VisibleSymbol,
        context: ApiLookupView,
        visited: MutableSet<LuaIdentifier>,
    ): XMakeType? = when (visibleSymbol) {
        is VisibleSymbol.Local ->
            inferFromDeclaration(visibleSymbol.declaration, context, visited)

        is VisibleSymbol.ImportedModule,
        is VisibleSymbol.InheritedApi,
        is VisibleSymbol.BuiltinModule,
        is VisibleSymbol.BuiltinApi -> visibleSymbol.inferredType
    }

    private fun inferFromDeclaration(
        identifier: LuaIdentifier,
        context: ApiLookupView,
        visited: MutableSet<LuaIdentifier>,
    ): XMakeType? {
        if (!visited.add(identifier)) {
            return null
        }

        val semantics = identifier.project.xmakeApi

        if (LuaIdentifierRoles.isLocalVariable(identifier) || LuaIdentifierRoles.isAssignmentTarget(identifier)) {
            val initializer = LuaAssignmentInitializerShapes.initializerExpression(identifier) ?: return null
            return inferExpressionType(initializer, context, visited, semantics)
        }

        return resolveIdentifierType(identifier, VisibleSymbolResolver.resolve(identifier, context), context, semantics)
    }

    private fun resolveIdentifierType(
        identifier: LuaIdentifier,
        visible: VisibleSymbol?,
        context: ApiLookupView,
        semantics: XMakeProjectSemantics,
    ): XMakeType? {
        VerifiedHookParameterTypeInference.resolveVerifiedParameterType(
            identifier,
            semantics,
        )?.let { return it }
        visible
            ?.inferredType
            ?.let { return it }
        if (visible is VisibleSymbol.Local) {
            return null
        }
        semantics.resolveType(identifier.text, context)?.let { return it }
        return null
    }

    private fun inferExpressionType(
        expression: PsiElement,
        context: ApiLookupView,
        visited: MutableSet<LuaIdentifier>,
        semantics: XMakeProjectSemantics,
    ): XMakeType? {
        ImportExpressionTypeInference.infer(expression)?.let { return it }
        LuaDirectExpressionShapes.functionCall(expression)
            ?.let { inferDirectCallExpressionType(it, context, visited, semantics) }
            ?.let { return it }

        val initializer = LuaDirectExpressionShapes.identifierExpression(expression) ?: return null
        val visibleInitializer = VisibleSymbolResolver.resolve(initializer, context)
        resolveIdentifierType(initializer, visibleInitializer, context, semantics)?.let { return it }

        return visibleInitializer?.let { inferFromVisibleSymbol(it, context, visited) }
    }

    private fun inferDirectCallExpressionType(
        functionCall: LuaFunctionCall,
        context: ApiLookupView,
        visited: MutableSet<LuaIdentifier>,
        semantics: XMakeProjectSemantics,
    ): XMakeType? {
        val calledIdentifier = LuaDirectExpressionShapes.functionCallTarget(functionCall) ?: return null

        val visibleCall = VisibleSymbolResolver.resolve(calledIdentifier, context)
        resolveIdentifierType(calledIdentifier, visibleCall, context, semantics)?.let { return it }

        return visibleCall?.let { inferFromVisibleSymbol(it, context, visited) }
    }

}
