package io.xmake.lang.lua.analysis

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaNameWrite
import io.xmake.lang.lua.psi.shape.nameWrites

/** Statements and their targets in source order. All lookups refer to the same write sites. */
internal class LuaWrites private constructor(val byStatement: Map<LuaStatement, List<LuaNameWrite>>) {
    val all: Sequence<LuaNameWrite> get() = byStatement.values.asSequence().flatten()

    /** Track chunk locals in one pass instead of resolving every global against all earlier statements. */
    val topLevelGlobals: List<LuaNameWrite> by lazy {
        val locals = mutableSetOf<String>()
        buildList {
            for (write in all) {
                ProgressManager.checkCanceled()
                if (!write.isTopLevelScope) continue
                val name = write.bareName?.name ?: continue
                if (write.declaresLocal) locals += name
                else if (name !in locals) add(write)
            }
        }
    }

    private val assignmentsByName by lazy {
        all.filter { it.bareName != null && !it.declaresLocal }.groupBy {
            ProgressManager.checkCanceled()
            it.name
        }
    }

    fun assignmentsTo(name: String): List<LuaNameWrite> = assignmentsByName[name].orEmpty()

    operator fun get(statement: LuaStatement): List<LuaNameWrite> = byStatement[statement].orEmpty()

    operator fun get(target: LuaIdentifier): LuaNameWrite? {
        val statement = PsiTreeUtil.getParentOfType(target, LuaStatement::class.java) ?: return null
        return this[statement].firstOrNull { it.bareName == target }
    }

    companion object {
        private val key = Key.create<CachedValue<LuaWrites>>("lua.writes")

        fun forFile(file: PsiFile): LuaWrites = CachedValuesManager.getCachedValue(file, key) {
            CachedValueProvider.Result.create(LuaWrites(collect(file)), file)
        }

        fun inScope(root: PsiElement): Sequence<LuaNameWrite> {
            if (root is PsiFile) return forFile(root).all
            return collect(root).values.asSequence().flatten()
        }

        private fun collect(root: PsiElement): Map<LuaStatement, List<LuaNameWrite>> {
            val statements = linkedMapOf<LuaStatement, List<LuaNameWrite>>()
            PsiTreeUtil.processElements(root) { element ->
                if (element is LuaStatement) {
                    ProgressManager.checkCanceled()
                    val writes = element.nameWrites()
                    if (writes.isNotEmpty()) statements[element] = writes
                }
                true
            }
            return statements
        }
    }
}
