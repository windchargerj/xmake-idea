package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaNameWrite

/** All description files share globals. Each file load and function call has its own locals. */
internal class DescriptionEnvironment {
    private val globals = mutableMapOf<String, Binding>()
    val globalWrites = mutableListOf<LuaIdentifier>()
    val writeCountAtRead = mutableMapOf<LuaIdentifier, Int>()

    /** Assignment changes the value of a local, but navigation still goes to its declaration. */
    class Binding(val declaration: LuaIdentifier, val write: LuaNameWrite?, val captured: Locals)

    class Locals private constructor(
        val load: FileLoad,
        private val body: LuaFunctionBody?,
        private val outer: Locals?,
    ) {
        constructor(load: FileLoad) : this(load, null, null)
        constructor(body: LuaFunctionBody, captured: Locals) : this(captured.load, body, captured)

        private val values = mutableMapOf<LuaIdentifier, Binding>()

        // Lua's lexical resolver already found the declaration. Locate its invocation.
        private fun ownerOf(declaration: LuaIdentifier): Locals {
            if (body == null || outer == null || PsiTreeUtil.isAncestor(body, declaration, true)) return this
            return outer.ownerOf(declaration)
        }

        fun resolve(declaration: LuaIdentifier): Binding {
            // Parameters without a known value still shadow globals and builtins.
            return ownerOf(declaration).values[declaration] ?: Binding(declaration, null, this)
        }

        fun assign(declaration: LuaIdentifier, write: LuaNameWrite) {
            // An assignment to an outer local can close over locals in the current call.
            ownerOf(declaration).values[declaration] = Binding(declaration, write, this)
        }
    }

    fun resolve(name: LuaIdentifier, locals: Locals): Binding? {
        val local = LuaNameVisibility.resolveBinding(name, environment = null) ?: return globals[name.name]
        return locals.resolve(local)
    }

    /** Evaluate all initializers before committing any target of the assignment. */
    fun assign(statement: LuaStatement, locals: Locals) {
        for (write in locals.load.source.writes[statement]) {
            val name = write.bareName ?: continue
            val local = write.rootBinding
            if (local != null) {
                locals.assign(local, write)
            } else {
                globals[name.name] = Binding(name, write, locals)
                globalWrites += name
            }
        }
    }

    /** Ordinary reads use the first evaluation. Call targets are also tracked per invocation. */
    fun recordRead(name: LuaIdentifier) {
        val readsName = if (LuaIdentifierRoles.isFunctionCall(name)) {
            !LuaIdentifierRoles.isMemberName(name)
        } else {
            LuaIdentifierRoles.isUnresolvedVariableCandidate(name)
        }
        if (readsName) writeCountAtRead.putIfAbsent(name, globalWrites.size)
    }
}
