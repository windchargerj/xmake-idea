package io.xmake.lang.xmake.analysis.query.reference

import com.intellij.openapi.application.ApplicationManager
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibilityResolver
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.ApiResolutionResult
import io.xmake.lang.xmake.analysis.resolution.identifier.XMakeIdentifierResolver
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver

internal object IdentifierReferenceDeclarationResolver {

    @RequiresReadLock
    fun resolve(element: LuaIdentifier): IdentifierReferenceDeclarationResolution? {
        val context = validContext(element) ?: return null
        resolveVisibleDeclarationElement(element, context)?.let {
            return IdentifierReferenceDeclarationResolution.Element(it)
        }

        return when (val result = resolveApi(element, context)) {
            is ApiResolutionResult.Resolved ->
                IdentifierReferenceDeclarationResolution.Api(
                    api = result.api,
                    virtualElement = resolveApiDeclarationElement(element, context)
                )

            is ApiResolutionResult.NotFound -> null
        }
    }

    private fun resolveApi(element: LuaIdentifier, context: ApiLookupView): ApiResolutionResult =
        XMakeIdentifierResolver.resolveIdentifier(element.project.xmakeApi, element, context)

    @RequiresReadLock
    private fun resolveApiDeclarationElement(
        element: LuaIdentifier,
        context: ApiLookupView
    ) = XMakeIdentifierResolver.resolveVirtualDeclarationElement(
        element.project.xmakeApi,
        element,
        context
    )

    private fun resolveVisibleDeclarationElement(
        element: LuaIdentifier,
        context: ApiLookupView
    ) =
        when {
            LuaIdentifierRoles.isGotoLabelReference(element) ->
                LuaLabelVisibility.resolveLabelReference(element)

            LuaIdentifierRoles.isLabel(element) -> element

            LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element) -> null

            else ->
                LuaNameVisibilityResolver.resolveLocal(element)
                    ?: XMakeVisibleOverlaySymbolResolver.resolveSyntheticDeclarationElement(element, context)
                    ?: XMakeVisibleOverlaySymbolResolver.descriptionGlobalDeclaration(element, context)
        }

    private fun validContext(element: LuaIdentifier): ApiLookupView? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (!element.isValid) return null
        val project = element.project
        if (project.isDisposed) return null
        val file = element.containingFile ?: return null
        if (!file.isValid || file.project !== project) return null
        return PsiApiLookupContext.forIdentifier(element)
    }
}
