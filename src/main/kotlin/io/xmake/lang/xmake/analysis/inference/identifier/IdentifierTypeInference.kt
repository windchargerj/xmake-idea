package io.xmake.lang.xmake.analysis.inference.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.shape.LuaAssignmentInitializerShapes
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.inference.hooks.VerifiedHookParameterTypeInference
import io.xmake.lang.xmake.analysis.inference.imports.ImportExpressionTypeInference
import io.xmake.lang.xmake.analysis.lookup.InferredValue
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType

object IdentifierTypeInference {

    fun inferType(identifier: LuaIdentifier, context: ApiLookupView): XMakeType? =
        inferValue(identifier, context)?.type

    internal fun inferValue(identifier: LuaIdentifier, context: ApiLookupView): InferredValue? =
        Inference(context).infer(identifier)

    private class Inference(private val context: ApiLookupView) {
        private val visited = mutableSetOf<LuaIdentifier>()

        fun infer(identifier: LuaIdentifier): InferredValue? {
            if (identifier.isAssignment()) return inferDeclaration(identifier)
            val symbol = VisibleSymbolResolver.resolve(identifier, context) ?: return inferDeclaration(identifier)
            return inferSymbol(symbol)
        }

        private fun inferSymbol(symbol: VisibleSymbol): InferredValue? = when (symbol) {
            is VisibleSymbol.LuaBinding -> inferDeclaration(symbol.declaration)
            else -> symbol.value
        }

        private fun inferDeclaration(identifier: LuaIdentifier): InferredValue? {
            if (!visited.add(identifier)) return null
            val api = identifier.project.xmakeAnalysis.catalog
            if (identifier.isAssignment()) {
                val initializer = LuaAssignmentInitializerShapes.initializerExpression(identifier) ?: return null
                return inferInitializer(initializer, api)
            }
            val symbol = VisibleSymbolResolver.resolve(identifier, context)
            return knownValue(identifier, symbol, api)
        }

        private fun LuaIdentifier.isAssignment(): Boolean =
            LuaIdentifierRoles.isLocalVariable(this) || LuaIdentifierRoles.isAssignmentTarget(this)

        private fun inferInitializer(expression: PsiElement, api: ProjectApiCatalog): InferredValue? {
            ImportExpressionTypeInference.inferValue(expression)?.let { return it }
            // Assigning a name copies its value. Calling that name does not.
            val reference = LuaDirectExpressionShapes.identifierExpression(expression) ?: return null
            val symbol = VisibleSymbolResolver.resolve(reference, context)
            return knownValue(reference, symbol, api) ?: symbol?.let(::inferSymbol)
        }

        private fun knownValue(
            identifier: LuaIdentifier,
            symbol: VisibleSymbol?,
            api: ProjectApiCatalog,
        ): InferredValue? {
            VerifiedHookParameterTypeInference.resolveVerifiedParameterType(identifier, api)?.let { return InferredValue(it) }
            symbol?.value?.let { return it }
            // Even an untyped local shadows a catalog entry with the same name.
            if (symbol is VisibleSymbol.LuaBinding) return null
            return api.resolveType(identifier.text, context)?.let { InferredValue(it) }
        }
    }
}
