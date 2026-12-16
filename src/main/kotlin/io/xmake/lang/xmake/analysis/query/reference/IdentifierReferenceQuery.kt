package io.xmake.lang.xmake.analysis.query.reference

import com.intellij.openapi.application.ApplicationManager
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.facts.IdentifierFacts
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierApiResolver
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver

/** What one identifier's reference answers: the declaration it resolves to, if any, and whether
 *  the platform may treat the identifier as a renameable reference candidate. */
internal data class IdentifierReferenceSemantics(
    val target: ReferenceTarget?,
    val isReferenceCandidate: Boolean
)

internal object IdentifierReferenceQuery {

    @RequiresReadLock
    fun semantics(element: LuaIdentifier): IdentifierReferenceSemantics {
        val facts = IdentifierFacts.forElement(element)
        return IdentifierReferenceSemantics(
            target = resolve(element),
            isReferenceCandidate = facts.isReferenceCandidate
        )
    }

    @RequiresReadLock
    fun resolve(element: LuaIdentifier): ReferenceTarget? {
        val context = validContext(element) ?: return null
        visibleDeclaration(element, context)?.let {
            return ReferenceTarget.Declaration(it)
        }

        val resolver = IdentifierApiResolver(element, context)
        val result = resolver.resolve()
        if (result !is ApiResolutionResult.Resolved) return null
        return ReferenceTarget.Api(
            api = result.api,
            importedDeclaration = resolver.findImportedMemberDeclaration()
        )
    }

    private fun visibleDeclaration(
        element: LuaIdentifier,
        context: ApiLookupView
    ) =
        when {
            LuaIdentifierRoles.isGotoLabelReference(element) ->
                LuaLabelVisibility.resolveLabelReference(element)

            LuaIdentifierRoles.isLabel(element) -> element

            LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element) -> null

            else ->
                LuaNameVisibility.resolveBinding(
                    element,
                    includeEnvironment = context.includesEnvironmentBindings,
                )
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
        return LookupContext.forIdentifier(element)
    }
}

private val IdentifierFacts.isReferenceCandidate: Boolean
    get() = when {
        call?.isFromStablePsi == false -> false
        classificationKind != null -> classificationKind.isReferenceCandidate
        else -> nameIssue != null
    }
