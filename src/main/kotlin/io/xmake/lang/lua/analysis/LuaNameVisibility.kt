package io.xmake.lang.lua.analysis

import com.intellij.psi.PsiElement
import com.intellij.psi.scope.PsiScopeProcessor
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaStatement

/** Newest writes first. A missing environment leaves only lexical captures visible. */
internal fun interface LuaEnvironment {
    fun writesBefore(place: PsiElement, offset: Int): Sequence<LuaIdentifier>

    companion object {
        val FILE = LuaEnvironment(LuaNameVisibility::environmentWritesBefore)
    }
}

/** Lexical declarations take precedence over implicit globals from top-level assignments. */
internal object LuaNameVisibility {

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
        val collect = PsiScopeProcessor { element, _ ->
            if (element is LuaIdentifier) visible.putIfAbsent(element.name, element)
            true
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

    fun environmentWrites(statement: LuaStatement): List<LuaIdentifier> =
        LuaWrites.forFile(statement.containingFile)[statement].mapNotNull { write ->
            write.bareName?.takeIf { write.rootBinding == null }
        }

    /** Standalone Lua has no project timeline. Only completed top-level writes are visible. */
    fun environmentWritesBefore(place: PsiElement, beforeOffset: Int): Sequence<LuaIdentifier> {
        val chunk = PsiTreeUtil.getParentOfType(place, LuaChunk::class.java) ?: return emptySequence()
        return LuaWrites.forFile(chunk.containingFile).topLevelGlobals.asReversed().asSequence()
            .filter { it.statement.textRange.endOffset <= beforeOffset }
            .map { it.declarationElement }
    }
}
