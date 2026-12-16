package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement

/**
 * The lexical global-write view of one description file.
 *
 * This is deliberately narrower than the execution trace. `byName` answers what a file's
 * top-level text introduces by name, so it excludes every function body; a declaration inside a
 * function is data until a caller resolves to that body. Branches proven unreachable by
 * literal conditions are excluded. Dynamic branches and loops stay candidates here.
 * The execution timeline in [DescriptionExecutionTrace] is the narrower, order-aware answer.
 */
internal object DescriptionGlobals {

    /** Top-level global writes outside function bodies and provably unreachable branches. */
    fun byName(psi: PsiFile): Map<String, PsiElement> =
        PsiTreeUtil.findChildrenOfType(psi, LuaStatement::class.java).asSequence()
            .filter { PsiTreeUtil.getParentOfType(it, LuaFunctionBody::class.java) == null }
            .filterNot(::isDefinitelyNotExecuted)
            .mapNotNull(DescriptionGlobals::writeOf)
            .sortedBy { it.textOffset }
            .distinctBy { it.text }
            .associate { it.text to it }

    /** The name a statement gives a global, when it gives one: `function name()` with one name,
     *  or an assignment to `name` that no visible local `name` takes. */
    fun writeOf(statement: LuaStatement): LuaIdentifier? {
        val first = LuaPsiVisibleLeaves.firstWithin(statement) ?: return null
        val name = when {
            first.text == "function" ->
                PsiTreeUtil.findChildOfType(statement, LuaFunctionName::class.java)
                    ?.let { PsiTreeUtil.findChildrenOfType(it, LuaIdentifier::class.java).singleOrNull() }

            first is LuaIdentifier && LuaIdentifierRoles.isAssignmentTarget(first) -> first
            else -> null
        } ?: return null
        return name.takeIf {
            LuaLexicalNameResolver.findVisibleLexicalDeclaration(it, it.text, it.textOffset) == null
        }
    }

    /** Whether an enclosing if branch is proven unreachable. */
    fun isDefinitelyNotExecuted(element: PsiElement): Boolean {
        var current: PsiElement? = element
        while (current != null && current !is LuaChunk) {
            val block = current as? LuaBlock
            val statement = block?.parent as? LuaStatement
            if (statement != null) {
                val flow = LuaLiteralBranches.of(statement) as? LuaLiteralBranches.If
                if (flow?.branches?.any { it.block == block && it.verdict == LuaLiteralBranches.Verdict.NEVER } == true) {
                    return true
                }
            }
            current = current.parent
        }
        return false
    }
}
