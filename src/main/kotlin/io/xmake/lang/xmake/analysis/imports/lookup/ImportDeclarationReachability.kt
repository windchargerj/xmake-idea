package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.context.DomainRegion
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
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
            val declarationElement = declaration.declarationElement ?: return@filter false
            when (declaration) {
                is PsiModuleImport ->
                    declarationElement.textRange.endOffset <= lookupOffset &&
                        declarationElement.reachesFromItsScript(place)

                is PsiAddImport ->
                    declaration.targetDomainType == PsiDomainContextQuery.enclosingConfigurationRegion(place)?.configurationType &&
                        declarationElement.reachesFromItsScope(place)
            }
        }
    }

    /** A module import reaches the script it is written in, once it stands there: xmake has
     *  `import` in scripts alone, where it binds into the environment of its caller, and every
     *  script runs in an environment of its own. */
    private fun PsiElement.reachesFromItsScript(place: PsiElement): Boolean {
        val state = PsiDomainContextQuery.stateAt(this)
        return state.domain == DomainKind.SCRIPT && state.region?.contains(place.textOffset) == true
    }

    /** `add_imports` reaches the scripts of the scope it is written in and, from the root scope,
     *  the scripts of every target, whose kind the root scope has (`core/base/interpreter.lua`,
     *  `interpreter:_api_within_scope`; `core/project/project.lua`, `project.interpreter`). */
    private fun PsiElement.reachesFromItsScope(place: PsiElement): Boolean {
        val declarationState = PsiDomainContextQuery.stateAt(this)
        val placeState = PsiDomainContextQuery.stateAt(place)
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
