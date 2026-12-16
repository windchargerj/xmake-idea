package io.xmake.lang.xmake.analysis.identifiers

import com.intellij.openapi.application.ApplicationManager
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.importDeclaration
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

internal object IdentifierReferenceQuery {

    @RequiresReadLock
    fun isReferenceCandidate(element: LuaIdentifier): Boolean {
        val facts = IdentifierFacts.forElement(element)
        if (facts.call?.isFromStablePsi == false) return false
        return facts.classificationKind?.isReferenceCandidate ?: (facts.nameIssue != null)
    }

    @RequiresReadLock
    fun resolve(element: LuaIdentifier): ReferenceTarget? {
        val context = validContext(element) ?: return null
        val resolver = IdentifierResolution(element, context)
        when (val symbol = resolver.visibleSymbol) {
            is VisibleSymbol.LuaBinding -> {
                val target = symbol.declaration
                // A plain Lua include parsed on demand has no physical navigation target.
                if (target.containingFile != element.containingFile && target.containingFile.virtualFile == null) return null
                return ReferenceTarget.Declaration(target)
            }
            is VisibleSymbol.ImportedModule ->
                element.importDeclaration(context)?.let {
                    return ReferenceTarget.Declaration(it)
                }
            else -> Unit
        }
        val result = resolver.resolve()
        if (result !is ApiResolutionResult.Resolved) return null
        return ReferenceTarget.Api(
            api = result.api,
            importedDeclaration = result.declaration?.resolveDeclarationElement()
        )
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
