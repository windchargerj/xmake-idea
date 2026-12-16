package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.analysis.context.enclosingConfigurationRegion
import io.xmake.lang.xmake.analysis.imports.syntax.PsiAddImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiModuleImport
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.catalog.api.DomainKind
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
        return state.domain == DomainKind.SCRIPT && state.region?.contains(place.textOffset) == true
    }

    // add_imports configures a scope and can follow the hook. At the root it applies to targets.
    private fun PsiAddImport.appliesToHook(place: PsiElement): Boolean {
        val call = importCall ?: return false
        if (targetDomainType != place.enclosingConfigurationRegion()?.configurationType) return false

        val state = call.domainState()
        return state.root == place.domainState().root && state.region?.contains(place.textOffset) == true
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
