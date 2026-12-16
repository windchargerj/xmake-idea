package io.xmake.lang.xmake.analysis.inference.imports

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.xmake.analysis.imports.importedValue
import io.xmake.lang.xmake.analysis.lookup.InferredValue
import io.xmake.lang.xmake.analysis.types.XMakeType

internal object ImportExpressionTypeInference {

    fun infer(expression: PsiElement): XMakeType? = inferValue(expression)?.type

    fun inferValue(expression: PsiElement): InferredValue? =
        LuaDirectExpressionShapes.functionCall(expression)?.importedValue()?.let(::InferredValue)
}
