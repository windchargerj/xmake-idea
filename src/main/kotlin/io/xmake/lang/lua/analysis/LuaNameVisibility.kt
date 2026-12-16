package io.xmake.lang.lua.analysis

import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.psi.ResolveState
import com.intellij.psi.scope.PsiScopeProcessor
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaStatement

/** Lexical declarations take precedence over implicit globals from top-level assignments. */
internal object LuaNameVisibility {

    private val TopLevelImplicitGlobalAssignmentsKey =
        Key.create<CachedValue<List<LuaIdentifier>>>("lua.top.level.implicit.global.assignments")

    /** Resolve a use or write to its binding site, including environment writes when allowed. */
    fun resolveBinding(element: LuaIdentifier, includeEnvironment: Boolean = true): LuaIdentifier? {
        if (LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element)) {
            return null
        }
        if (LuaIdentifierRoles.isAssignmentTarget(element)) {
            return LuaLexicalNameResolver.findVisibleLexicalDeclaration(element, element.name)
                ?: element.takeIf { includeEnvironment }
        }

        if (LuaIdentifierRoles.isBindingName(element)) {
            return element.takeIf { includeEnvironment || !it.isEnvironmentBound() }
        }

        return findBinding(element, element.name, includeEnvironment = includeEnvironment)
    }

    fun visibleBindings(
        place: PsiElement,
        beforeOffset: Int = place.textOffset,
        includeEnvironment: Boolean = true
    ): List<LuaIdentifier> {
        // The scope walk visits the innermost, most recent declaration first.
        val visible = linkedMapOf<String, LuaIdentifier>()
        val collect = object : PsiScopeProcessor {
            override fun execute(element: PsiElement, state: ResolveState): Boolean {
                if (element is LuaIdentifier && (includeEnvironment || !element.isEnvironmentBound())) {
                    visible.putIfAbsent(element.name, element)
                }
                return true
            }
        }
        LuaLexicalNameResolver.processVisibleLexicalDeclarations(place, collect, beforeOffset = beforeOffset)
        if (includeEnvironment) {
            for (assignment in implicitGlobalAssignments(place, beforeOffset)) {
                visible.putIfAbsent(assignment.name, assignment)
            }
        }
        return visible.values.toList()
    }

    fun findBinding(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset,
        includeEnvironment: Boolean = true
    ): LuaIdentifier? {
        val lexical = LuaLexicalNameResolver.findVisibleLexicalDeclaration(place, name, beforeOffset)
        if (!includeEnvironment) return lexical?.takeUnless { it.isEnvironmentBound() }
        return lexical ?: findImplicitGlobalAssignment(place, name, beforeOffset)
    }

    /** A bare function declaration may reassign a visible local instead of creating a global. */
    private fun LuaIdentifier.isEnvironmentBound(): Boolean {
        if (LuaIdentifierRoles.isAssignmentTarget(this)) return true
        if (LuaIdentifierRoles.isBareFunctionAssignment(this)) {
            return LuaLexicalNameResolver.findVisibleLexicalDeclaration(this, name, textOffset) == null
        }
        return false
    }

    private fun findImplicitGlobalAssignment(place: PsiElement, name: String, beforeOffset: Int): LuaIdentifier? {
        return implicitGlobalAssignments(place, beforeOffset).firstOrNull { assignment ->
            assignment.name == name &&
                LuaLexicalNameResolver.findVisibleLexicalDeclaration(assignment, name) == null
        }
    }

    private fun implicitGlobalAssignments(place: PsiElement, beforeOffset: Int): List<LuaIdentifier> {
        val chunk = PsiTreeUtil.getParentOfType(place, LuaChunk::class.java) ?: return emptyList()
        return topLevelImplicitGlobalAssignments(chunk).filter { it.textOffset < beforeOffset }
    }

    private fun topLevelImplicitGlobalAssignments(chunk: LuaChunk): List<LuaIdentifier> =
        CachedValuesManager.getCachedValue(chunk, TopLevelImplicitGlobalAssignmentsKey) {
            CachedValueProvider.Result.create(
                scanTopLevelImplicitGlobalAssignments(chunk),
                PsiModificationTracker.MODIFICATION_COUNT,
                chunk
            )
        }

    private fun scanTopLevelImplicitGlobalAssignments(chunk: LuaChunk): List<LuaIdentifier> {
        val block = PsiTreeUtil.findChildOfType(chunk, LuaBlock::class.java) ?: return emptyList()
        return PsiTreeUtil.getChildrenOfTypeAsList(block, LuaStatement::class.java)
            .asSequence()
            .flatMap { statement ->
                PsiTreeUtil.findChildrenOfType(statement, LuaIdentifier::class.java)
                    .asSequence()
                    .filter { PsiTreeUtil.getParentOfType(it, LuaStatement::class.java) == statement }
            }
            .filter { LuaIdentifierRoles.isAssignmentTarget(it) }
            .sortedByDescending { it.textOffset }
            .toList()
    }
}
