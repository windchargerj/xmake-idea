package io.xmake.lang.xmake.analysis.inference.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.shape.LuaAssignmentInitializerShapes
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.inference.hooks.VerifiedHookParameterTypeInference
import io.xmake.lang.xmake.analysis.inference.imports.ImportExpressionTypeInference
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType

object IdentifierTypeInference {

    fun inferType(identifier: LuaIdentifier, context: ApiLookupView): XMakeType? =
        Inference(context).infer(identifier)

    private class Inference(private val context: ApiLookupView) {
        private val visited = mutableSetOf<LuaIdentifier>()

        fun infer(identifier: LuaIdentifier): XMakeType? {
            if (identifier.isAssignment()) return inferDeclaration(identifier)
            val symbol = VisibleSymbolResolver.resolve(identifier, context) ?: return inferDeclaration(identifier)
            return inferSymbol(symbol)
        }

        private fun inferSymbol(symbol: VisibleSymbol): XMakeType? = when (symbol) {
            is VisibleSymbol.LuaBinding -> inferDeclaration(symbol.declaration)
            else -> symbol.inferredType
        }

        private fun inferDeclaration(identifier: LuaIdentifier): XMakeType? {
            if (!visited.add(identifier)) return null
            val api = identifier.project.xmakeApi
            if (identifier.isAssignment()) {
                val initializer = LuaAssignmentInitializerShapes.initializerExpression(identifier) ?: return null
                return inferInitializer(initializer, api)
            }
            val symbol = VisibleSymbolResolver.resolve(identifier, context)
            return knownType(identifier, symbol, api)
        }

        private fun LuaIdentifier.isAssignment(): Boolean =
            LuaIdentifierRoles.isLocalVariable(this) || LuaIdentifierRoles.isAssignmentTarget(this)

        private fun inferInitializer(expression: PsiElement, api: XMakeProjectSemantics): XMakeType? {
            ImportExpressionTypeInference.infer(expression)?.let { return it }
            val reference = LuaDirectExpressionShapes.functionCall(expression)
                ?.let(LuaDirectExpressionShapes::functionCallTarget)
                ?: LuaDirectExpressionShapes.identifierExpression(expression)
                ?: return null
            val symbol = VisibleSymbolResolver.resolve(reference, context)
            return knownType(reference, symbol, api) ?: symbol?.let(::inferSymbol)
        }

        private fun knownType(
            identifier: LuaIdentifier,
            symbol: VisibleSymbol?,
            api: XMakeProjectSemantics,
        ): XMakeType? {
            VerifiedHookParameterTypeInference.resolveVerifiedParameterType(identifier, api)?.let { return it }
            symbol?.inferredType?.let { return it }
            // Even an untyped local shadows a catalog entry with the same name.
            if (symbol is VisibleSymbol.LuaBinding) return null
            return api.resolveType(identifier.text, context)
        }
    }
}
