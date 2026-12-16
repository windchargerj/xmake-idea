package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.scopes.domainState
import io.xmake.lang.xmake.analysis.scopes.enclosingConfigurationRegion
import io.xmake.lang.xmake.analysis.imports.syntax.PsiAddImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiModuleImport
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.language.XMakeFile

internal object ImportDeclarationReachability {

    fun filter(
        declarations: List<PsiImport>,
        place: PsiElement?,
        lookupOffset: Int
    ): List<PsiImport> {
        if (place == null || place is XMakeFile) return declarations

        return declarations.filter { declaration ->
            when (declaration) {
                is PsiModuleImport -> declaration.isVisibleInScript(place, lookupOffset)
                is PsiAddImport -> declaration.appliesToHook(place)
            }
        }
    }

    // import() and inherit() bind names only after the call, in the script that ran it.
    private fun PsiModuleImport.isVisibleInScript(place: PsiElement, lookupOffset: Int): Boolean {
        val call = importCall ?: return false
        if (call.textRange.endOffset > lookupOffset) return false

        val state = call.domainState()
        return state.lookupView.hasScriptScope && state.region.contains(place.textOffset)
    }

    // add_imports configures a scope and can follow the hook. At the root it applies to targets.
    private fun PsiAddImport.appliesToHook(place: PsiElement): Boolean {
        val call = importCall ?: return false
        if (targetScopeKind != place.enclosingConfigurationRegion()?.configurationScopeKind) return false

        val state = call.domainState()
        return state.primaryScope.root == place.domainState().primaryScope.root && state.region.contains(place.textOffset)
    }

    private fun DomainRegion.contains(offset: Int): Boolean {
        val start = rangeStartOffset ?: return false
        val end = rangeEndOffset ?: return false
        return if (start == end) {
            offset == start
        } else {
            offset in start until end
        }
    }
}
