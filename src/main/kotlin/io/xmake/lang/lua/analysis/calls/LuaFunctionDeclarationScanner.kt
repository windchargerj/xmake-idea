package io.xmake.lang.lua.analysis.calls

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.analysis.LuaLiteralBranches.Verdict
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaNameWrite
import io.xmake.lang.lua.psi.shape.nameWrites

internal class LuaFunctionDeclarationScan(val writes: List<LuaNameWrite>) {
    val declarations: List<LuaNameWrite> get() = writes.filter { it.body != null }

    /** A local shadows the environment from its declaration onward, even without an initializer. */
    fun topLevelGlobalWrites(): Sequence<LuaNameWrite> = sequence {
        val locals = mutableSetOf<String>()
        for (write in writes) {
            if (!write.isTopLevelScope) continue
            val name = write.bareName?.name ?: continue
            if (write.declaresLocal) locals += name
            else if (name !in locals) yield(write)
        }
    }
}

/** Within one function or the chunk, only completed writes can supply a call or return. */
internal fun LuaStatement.reachabilityAt(offset: Int): Verdict {
    if (textRange.endOffset > offset) return Verdict.NEVER
    var verdict = Verdict.ALWAYS
    var block = parent as? LuaBlock
    while (block != null) {
        val owner = block.parent as? LuaStatement ?: break
        if (!block.textRange.containsOffset(offset)) {
            when (val flow = LuaLiteralBranches.of(owner)) {
                LuaLiteralBranches.Unconditional -> Unit
                LuaLiteralBranches.Uncertain -> verdict = Verdict.MAYBE
                is LuaLiteralBranches.If -> {
                    val branch = flow.branches.firstOrNull { it.block == block }
                    if (owner.textRange.containsOffset(offset) || branch?.verdict == Verdict.NEVER) return Verdict.NEVER
                    if (branch?.verdict != Verdict.ALWAYS) verdict = Verdict.MAYBE
                }
            }
        }
        block = owner.parent as? LuaBlock
    }
    return verdict
}

internal object LuaFunctionDeclarationScanner {

    private val SIMPLE_FUNCTION_NAME = Regex("""[A-Za-z_][A-Za-z0-9_]*""")

    fun isSimpleFunctionName(name: String): Boolean =
        SIMPLE_FUNCTION_NAME.matches(name)

    fun scan(root: PsiElement): LuaFunctionDeclarationScan? {
        val writes = mutableListOf<LuaNameWrite>()
        var hasLua = false
        PsiTreeUtil.processElements(root) { element ->
            when (element) {
                is LuaChunk -> hasLua = true
                is LuaStatement -> {
                    ProgressManager.checkCanceled()
                    hasLua = true
                    writes += element.nameWrites()
                }
            }
            true
        }
        return if (hasLua) LuaFunctionDeclarationScan(writes) else null
    }
}
