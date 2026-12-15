package io.xmake.lang.xmake.analysis.inference.imports

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.types.XMakeType

internal object ImportExpressionTypeInference {

    fun infer(expression: PsiElement): XMakeType? {
        val functionCall = LuaDirectExpressionShapes.functionCall(expression) ?: return null
        return ImportCallReturnTypeResolver(functionCall.project, functionCall.project.xmakeApi)
            .resolve(functionCall)
    }
}
