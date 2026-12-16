package io.xmake.lang.xmake.analysis.inference.identifier

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.analysis.LuaLocalAssignments
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.shape.LuaAssignmentInitializerShapes
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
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

    internal fun inferValue(identifier: LuaIdentifier, context: ApiLookupView): InferredValue? {
        if (identifier.isAssignment()) return inferFromWrite(identifier, context)
        return when (val symbol = VisibleSymbolResolver.resolve(identifier, context)) {
            is VisibleSymbol.LuaBinding -> valueAt(symbol, identifier, identifier.textOffset, context)
            null -> knownValue(identifier, context)
            else -> symbol.value
        }
    }

    internal fun valueAt(
        binding: VisibleSymbol.LuaBinding,
        place: PsiElement,
        beforeOffset: Int,
        context: ApiLookupView,
    ): InferredValue? {
        val source = LuaLocalAssignments.valueSource(binding.declaration, place, beforeOffset) ?: return null
        return inferFromWrite(source, context)
    }

    private fun inferFromWrite(source: LuaIdentifier, context: ApiLookupView): InferredValue? {
        // Follow copies at each RHS, not at the final use. The same local may have several writes.
        val visited = mutableSetOf<LuaIdentifier>()
        var write = source
        while (visited.add(write)) {
            ProgressManager.checkCanceled()
            if (!write.isAssignment()) return knownValue(write, context)
            val initializer = LuaAssignmentInitializerShapes.initializerExpression(write) ?: return null
            ImportExpressionTypeInference.inferValue(initializer)?.let { return it }
            val reference = LuaDirectExpressionShapes.identifierExpression(initializer) ?: return null
            when (val symbol = VisibleSymbolResolver.resolve(reference, context)) {
                is VisibleSymbol.LuaBinding -> {
                    write = LuaLocalAssignments.valueSource(symbol.declaration, reference, reference.textOffset)
                        ?: return null
                }
                null -> return knownValue(reference, context)
                else -> return symbol.value
            }
        }
        return null
    }

    private fun LuaIdentifier.isAssignment(): Boolean =
        LuaIdentifierRoles.isLocalVariable(this) || LuaIdentifierRoles.isAssignmentTarget(this)

    private fun knownValue(identifier: LuaIdentifier, context: ApiLookupView): InferredValue? {
        val api = identifier.project.xmakeAnalysis.catalog
        VerifiedHookParameterTypeInference.resolveVerifiedParameterType(identifier, api)?.let { return InferredValue(it) }
        // A lexical binding with an unknown value still shadows catalog names.
        if (LuaIdentifierRoles.isBindingName(identifier)) return null
        return api.resolveType(identifier.text, context)?.let { InferredValue(it) }
    }
}
