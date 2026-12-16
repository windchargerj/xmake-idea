package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.analysis.context.enclosingConfigurationRegion
import io.xmake.lang.xmake.analysis.script.imports.PsiAddImport
import io.xmake.lang.xmake.analysis.script.imports.PsiImport
import io.xmake.lang.xmake.analysis.script.imports.PsiModuleImport
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.language.XMakeFile

internal object ImportDeclarationReachability {

    fun filter(
        declarations: List<PsiImport>,
        place: PsiElement?,
        lookupOffset: Int
    ): List<PsiImport> {
        if (place == null || place is XMakeFile) {
            return declarations
        }
        return declarations.filter { declaration ->
            val importCall = declaration.importCall ?: return@filter false
            when (declaration) {
                is PsiModuleImport ->
                    importCall.textRange.endOffset <= lookupOffset &&
                        importCall.reachesFromItsScript(place)

                is PsiAddImport -> {
                    val region = place.enclosingConfigurationRegion()
                    declaration.targetDomainType == region?.configurationType &&
                        importCall.reachesFromItsScope(place)
                }
            }
        }
    }

    // Each script has its own environment, so an import cannot leak into a sibling script.
    private fun PsiElement.reachesFromItsScript(place: PsiElement): Boolean {
        val state = this.domainState()
        return state.domain == DomainKind.SCRIPT && state.region?.contains(place.textOffset) == true
    }

    // Root-level add_imports applies to every target in the same description root.
    private fun PsiElement.reachesFromItsScope(place: PsiElement): Boolean {
        val declarationState = this.domainState()
        val placeState = place.domainState()
        if (declarationState.root != placeState.root) {
            return false
        }
        return declarationState.region?.contains(place.textOffset) == true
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
