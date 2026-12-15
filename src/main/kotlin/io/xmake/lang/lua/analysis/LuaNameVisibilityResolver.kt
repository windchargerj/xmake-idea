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

/** The declaration a name at a place in a Lua file resolves to: the one a scope around it made,
 *  or an assignment to that name at the top level of the file, which Lua takes as a global and
 *  the editor still resolves while the file is being written. */
internal object LuaNameVisibilityResolver {

    private val TopLevelImplicitGlobalAssignmentsKey =
        Key.create<CachedValue<List<LuaIdentifier>>>("lua.top.level.implicit.global.assignments")

    fun resolveLocal(element: LuaIdentifier): PsiElement? {
        if (LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element)) {
            return null
        }
        if (LuaIdentifierRoles.isAssignmentTarget(element)) {
            LuaLexicalNameResolver.findVisibleLexicalDeclaration(element, element.name, element.textOffset)
                ?.let { return it }
            return element
        }

        if (LuaIdentifierRoles.isDeclaration(element)) {
            return element
        }

        val name = element.name
        LuaLexicalNameResolver.findVisibleLexicalDeclaration(element, name, element.textOffset)?.let { return it }
        return findImplicitGlobalAssignment(element, name, element.textOffset)
    }

    fun visibleDeclarations(place: PsiElement, beforeOffset: Int = place.textOffset): List<LuaIdentifier> {
        val visible = mutableListOf<LuaIdentifier>()
        val seenNames = mutableSetOf<String>()

        fun record(declaration: LuaIdentifier) {
            val name = declaration.name
            if (seenNames.add(name)) {
                visible += declaration
            }
        }

        LuaLexicalNameResolver.processVisibleLexicalDeclarations(
            place = place,
            processor = object : PsiScopeProcessor {
                override fun execute(element: PsiElement, state: ResolveState): Boolean {
                    (element as? LuaIdentifier)?.let(::record)
                    return true
                }
            },
            beforeOffset = beforeOffset
        )
        implicitGlobalAssignments(place, beforeOffset).forEach(::record)

        return visible
    }

    fun findVisibleDeclaration(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset
    ): LuaIdentifier? {
        LuaLexicalNameResolver.findVisibleLexicalDeclaration(place, name, beforeOffset)?.let { return it }
        return findImplicitGlobalAssignment(place, name, beforeOffset)
    }

    private fun findImplicitGlobalAssignment(place: PsiElement, name: String, beforeOffset: Int): LuaIdentifier? {
        val chunk = PsiTreeUtil.getParentOfType(place, LuaChunk::class.java) ?: return null
        val assignments = implicitGlobalAssignments(chunk, beforeOffset)
            .asSequence()
            .filter { it.name == name }

        return assignments.firstOrNull { assignment ->
            LuaLexicalNameResolver.findVisibleLexicalDeclaration(assignment, name, assignment.textOffset) == null
        }
    }

    private fun implicitGlobalAssignments(place: PsiElement, beforeOffset: Int): List<LuaIdentifier> {
        val chunk = PsiTreeUtil.getParentOfType(place, LuaChunk::class.java) ?: return emptyList()
        return implicitGlobalAssignments(chunk, beforeOffset)
    }

    private fun implicitGlobalAssignments(chunk: LuaChunk, beforeOffset: Int): List<LuaIdentifier> {
        return topLevelImplicitGlobalAssignments(chunk)
            .asSequence()
            .filter { it.textOffset < beforeOffset }
            .sortedByDescending { it.textOffset }
            .toList()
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
