package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.imports.syntax.PsiAddImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiModuleImport
import io.xmake.lang.xmake.analysis.scopes.domainState
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.xmakeScopes
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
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

    // add_imports can follow a hook. A shared configuration region proves ownership even
    // when the namespace depends on a condition before the configuration was opened.
    private fun PsiAddImport.appliesToHook(place: PsiElement): Boolean {
        val call = importCall ?: return false
        val scopes = place.containingFile.xmakeScopes()
        val declaration = scopes.regionAt(call.textOffset)
        if (!declaration.contains(place.textOffset) || !call.executesWith(place)) return false
        if (declaration.lookupView.allScopes { it.configurationScopeKind == targetScopeKind }) {
            return scopes.enclosingDescriptionRegion(place.textOffset) === declaration
        }

        // Only targets inherit a description root's imports, and only within that known root.
        if (targetScopeKind != ConfigurationScopeKind.TARGET) return false
        val target = scopes.enclosingConfigurationRegion(place.textOffset) ?: return false
        return target.lookupView.allScopes { configuration ->
            configuration.configurationScopeKind == targetScopeKind &&
                declaration.lookupView.allScopes { it.isDescription && it.root == configuration.root }
        }
    }

    private fun PsiElement.executesWith(place: PsiElement): Boolean {
        for (block in generateSequence(parent) { it.parent }.filterIsInstance<LuaBlock>()) {
            val owner = block.parent as? LuaStatement ?: continue
            when (val flow = LuaLiteralBranches.of(owner)) {
                LuaLiteralBranches.Unconditional -> continue
                LuaLiteralBranches.Uncertain -> Unit
                is LuaLiteralBranches.If -> {
                    val branch = flow.branches.firstOrNull { it.block == block } ?: return false
                    if (branch.verdict == LuaLiteralBranches.Verdict.NEVER) return false
                    if (branch.verdict == LuaLiteralBranches.Verdict.ALWAYS) continue
                }
            }
            if (!block.textRange.contains(place.textOffset)) return false
        }
        return true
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
