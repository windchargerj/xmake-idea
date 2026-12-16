package io.xmake.lang.lua.analysis

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches.Verdict
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles

/** A write changes the value of a lexical binding without changing its declaration. */
internal object LuaLocalAssignments {
    /** The initializer or assignment supplying a read. Null means the last write is uncertain. */
    fun valueSource(declaration: LuaIdentifier, place: PsiElement, beforeOffset: Int): LuaIdentifier? {
        if (!LuaIdentifierRoles.isLexicalBinding(declaration)) return declaration
        val writes = LuaWrites.forFile(declaration.containingFile).assignmentsTo(declaration.name)
        if (writes.isEmpty()) return declaration
        val function = declaration.enclosingFunction()
        val captured = place.enclosingFunction() != function
        var source: LuaIdentifier? = declaration
        for (write in writes) {
            ProgressManager.checkCanceled()
            val target = write.declarationElement
            if (target.textOffset <= declaration.textOffset || write.rootBinding != declaration) continue
            // Source order does not determine when a closure reads or changes a captured local.
            if (captured) return null
            if (target.enclosingFunction() != function) {
                if (target.textOffset < beforeOffset) return null
                continue
            }
            source = when (write.statement.writeEffectAt(beforeOffset, declaration)) {
                Verdict.ALWAYS -> target
                Verdict.MAYBE -> null
                Verdict.NEVER -> source
            }
        }
        return source
    }

    private fun PsiElement.enclosingFunction() = PsiTreeUtil.getParentOfType(this, LuaFunctionBody::class.java)
}
