package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

/** Selects the [ApiLookupView] for a position or a name being resolved. */
internal object LookupContext {

    fun at(element: PsiElement): ApiLookupView =
        element.withScopeSnapshot { _, snapshot -> snapshot.viewAt(element) }

    fun at(file: PsiFile, offset: Int): ApiLookupView =
        file.withScopeSnapshot { _, snapshot ->
            val position = offset.coerceIn(0, file.textLength)
            file.findElementAt(position)?.let { snapshot.argumentView(it) }
                ?: snapshot.fileScope.regionAt(position).lookupView
        }

    fun forIdentifier(identifier: LuaIdentifier): ApiLookupView =
        identifier.withScopeSnapshot { _, snapshot -> snapshot.viewForIdentifier(identifier) }
}
