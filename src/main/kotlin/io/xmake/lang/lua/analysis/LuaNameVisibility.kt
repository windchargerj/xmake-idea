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
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaVariableDefinition
import io.xmake.lang.lua.psi.LuaVariableList

/** Newest writes first. A missing environment leaves only lexical captures visible. */
internal fun interface LuaEnvironment {
    fun writesBefore(place: PsiElement, offset: Int): Sequence<LuaIdentifier>

    companion object {
        val FILE = LuaEnvironment(LuaNameVisibility::environmentWritesBefore)
    }
}

/** Lexical declarations take precedence over implicit globals from top-level assignments. */
internal object LuaNameVisibility {

    private val EnvironmentWritesKey =
        Key.create<CachedValue<List<LuaIdentifier>>>("lua.environment.writes")

    /** Resolve a use or write to its binding site, including environment writes when allowed. */
    fun resolveBinding(element: LuaIdentifier, environment: LuaEnvironment? = LuaEnvironment.FILE): LuaIdentifier? {
        if (LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element)) {
            return null
        }
        if (LuaIdentifierRoles.isNameWrite(element)) {
            return LuaLexicalNameResolver.findVisibleLexicalDeclaration(element, element.name)
                ?: element.takeIf { environment != null }
        }

        if (LuaIdentifierRoles.isBindingName(element)) {
            return element
        }

        return findBinding(element, element.name, environment = environment)
    }

    fun visibleBindings(
        place: PsiElement,
        beforeOffset: Int = place.textOffset,
        environment: LuaEnvironment? = LuaEnvironment.FILE
    ): List<LuaIdentifier> {
        // The scope walk visits the innermost, most recent declaration first.
        val visible = linkedMapOf<String, LuaIdentifier>()
        val collect = object : PsiScopeProcessor {
            override fun execute(element: PsiElement, state: ResolveState): Boolean {
                if (element is LuaIdentifier) {
                    visible.putIfAbsent(element.name, element)
                }
                return true
            }
        }
        LuaLexicalNameResolver.processVisibleLexicalDeclarations(place, collect, beforeOffset = beforeOffset)
        if (environment != null) {
            for (assignment in environment.writesBefore(place, beforeOffset)) {
                visible.putIfAbsent(assignment.name, assignment)
            }
        }
        return visible.values.toList()
    }

    fun findBinding(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset,
        environment: LuaEnvironment? = LuaEnvironment.FILE
    ): LuaIdentifier? {
        val lexical = LuaLexicalNameResolver.findVisibleLexicalDeclaration(place, name, beforeOffset)
        if (lexical != null || environment == null) return lexical
        return environment.writesBefore(place, beforeOffset).firstOrNull { it.name == name }
    }

    /** Both x = ... and function x() ... end assign to an existing local or parameter first. */
    fun LuaIdentifier.isEnvironmentBound(): Boolean =
        LuaIdentifierRoles.isNameWrite(this) && !LuaLexicalNameResolver.hasVisibleLexicalDeclaration(this, name)

    /** Lexical writes refer back to their declaration. Each environment write is its own target. */
    fun LuaIdentifier.isSymbolDeclaration(): Boolean =
        if (LuaIdentifierRoles.isNameWrite(this)) isEnvironmentBound() else LuaIdentifierRoles.isDeclarationName(this)

    fun environmentWrites(statement: LuaStatement): List<LuaIdentifier> {
        val variables = PsiTreeUtil.getChildOfType(statement, LuaVariableList::class.java)
        if (variables != null) {
            return PsiTreeUtil.getChildrenOfTypeAsList(variables, LuaVariableDefinition::class.java)
                .mapNotNull { LuaPsiVisibleLeaves.firstWithin(it) as? LuaIdentifier }
                .filter { it.isEnvironmentBound() }
        }
        if (LuaPsiVisibleLeaves.firstWithin(statement)?.text != "function") return emptyList()
        val path = PsiTreeUtil.findChildOfType(statement, LuaFunctionName::class.java) ?: return emptyList()
        val name = PsiTreeUtil.findChildrenOfType(path, LuaIdentifier::class.java).singleOrNull()
        return listOfNotNull(name?.takeIf { it.isEnvironmentBound() })
    }

    /** Standalone Lua has no project timeline. Only completed top-level writes are visible. */
    fun environmentWritesBefore(place: PsiElement, beforeOffset: Int): Sequence<LuaIdentifier> {
        val chunk = PsiTreeUtil.getParentOfType(place, LuaChunk::class.java) ?: return emptySequence()
        val writes = CachedValuesManager.getCachedValue(chunk, EnvironmentWritesKey) {
            val block = PsiTreeUtil.findChildOfType(chunk, LuaBlock::class.java)
            val assignments = PsiTreeUtil.getChildrenOfTypeAsList(block, LuaStatement::class.java)
                .flatMap(::environmentWrites)
            CachedValueProvider.Result.create(assignments, PsiModificationTracker.MODIFICATION_COUNT, chunk)
        }
        return writes.asReversed().asSequence().filter {
            val statement = PsiTreeUtil.getParentOfType(it, LuaStatement::class.java)
            statement != null && statement.textRange.endOffset <= beforeOffset
        }
    }
}
