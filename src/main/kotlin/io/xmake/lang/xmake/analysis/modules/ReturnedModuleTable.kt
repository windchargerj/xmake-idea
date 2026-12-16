package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches.Verdict
import io.xmake.lang.lua.analysis.calls.LuaFunctionDeclarationScan
import io.xmake.lang.lua.analysis.calls.reachabilityAt
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaReturnStatement
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.lua.psi.shape.LuaNameWrite
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.lua.psi.shape.isAtChunkLevel
import io.xmake.lang.lua.psi.shape.unparenthesized

/** The core loader takes the first result of the chunk. A return inside a function belongs
 * to that function, while a conditional exit from the chunk makes its result uncertain. */
internal object ReturnedModuleTable {
    fun members(file: PsiFile, scan: LuaFunctionDeclarationScan): List<PsiModuleExport> {
        val exit = PsiTreeUtil.findChildrenOfType(file, LuaReturnStatement::class.java)
            .singleOrNull { it.outsideFunction() } ?: return emptyList()
        if (!exit.isAtChunkLevel() || PsiTreeUtil.findChildOfType(file, PsiErrorElement::class.java) != null) return emptyList()
        val result = exit.child<LuaExpressionList>()?.getExpressions()?.firstOrNull() ?: return emptyList()

        val tables = mutableMapOf<String, Table>()
        for ((statement, writes) in scan.writes.groupBy { it.statement }) {
            ProgressManager.checkCanceled()
            if (!statement.outsideFunction()) continue
            val verdict = statement.reachabilityAt(exit.textOffset)
            if (verdict == Verdict.NEVER) continue

            // Evaluate all values and member receivers before rebinding any name (M, N = N, M).
            val bindings = mutableMapOf<String, Table?>()
            for (write in writes) {
                if (!write.isTopLevelScope && write.targetsBlockLocal()) continue
                if (verdict == Verdict.MAYBE) {
                    // A possible reassignment can invalidate a known table, but cannot establish one.
                    write.bareName?.let { tables.remove(it.name) }
                    continue
                }
                when (write.path.size) {
                    1 -> bindings[write.name] = write.value?.takeIf { write.body == null }
                        ?.let { tableValue(it, tables, write.name) }
                    2 -> tables[write.path.first().name]?.writeMember(write)
                }
            }
            for ((name, table) in bindings) {
                if (table == null) tables.remove(name) else tables[name] = table
            }
        }
        return tableValue(result, tables)?.exports().orEmpty()
    }

    private fun PsiElement.outsideFunction() = PsiTreeUtil.getParentOfType(this, LuaFunctionBody::class.java) == null

    private fun LuaNameWrite.targetsBlockLocal(): Boolean {
        if (declaresLocal) return true
        val receiver = path.first()
        val local = LuaLexicalNameResolver.findVisibleLexicalDeclaration(receiver, receiver.name) ?: return false
        return PsiTreeUtil.getParentOfType(local, LuaStatement::class.java)?.isAtChunkLevel() != true
    }

    private fun tableValue(value: PsiElement, tables: Map<String, Table>, localName: String? = null): Table? {
        val expression = value.unparenthesized()
        LuaDirectExpressionShapes.identifierExpression(expression)?.let { return tables[it.name] }
        LuaStaticTableConstructors.table(expression)?.let { return Table(it) }

        // Xmake core commonly uses local M = M or {}.
        val operands = expression.children.filterIsInstance<LuaExpression>()
        if (localName != null && operands.size == 2 && PsiTreeUtil.prevVisibleLeaf(operands.last())?.text == "or") {
            if (LuaDirectExpressionShapes.identifierExpression(operands.first())?.name != localName) return null
            return tables[localName] ?: LuaStaticTableConstructors.table(operands.last())?.let(::Table)
        }

        // setmetatable returns its first argument. Do not follow arbitrary calls or chained accesses.
        val call = LuaDirectExpressionShapes.functionCall(expression) ?: return null
        val name = call.firstChild as? LuaIdentifier ?: return null
        val args = call.lastChild as? LuaArgs ?: return null
        if (name.name != "setmetatable" || PsiTreeUtil.skipWhitespacesAndCommentsForward(name) != args) return null
        if (LuaLexicalNameResolver.hasVisibleLexicalDeclaration(name, name.name)) return null
        val arguments = args.arguments
        if (arguments.size != 2) return null
        return tableValue(arguments.first(), tables)
    }

    private class Table(constructor: LuaTableConstructor) {
        private val methods = linkedMapOf<String, PsiElement>()
        private val fields = linkedMapOf<String, PsiElement>()

        init {
            for (field in constructor.child<LuaFieldList>()?.children.orEmpty()) {
                val key = field.firstChild ?: continue
                if (field.lastChild?.textMatches("nil") == true) continue
                if (key is LuaIdentifier && LuaIdentifierRoles.isTableKey(key)) {
                    fields.putIfAbsent(key.name, key)
                } else if (key.text == "[") {
                    val index = field.child<LuaExpression>() ?: continue
                    val name = LuaStaticStringLiterals.exactUnescapedStaticContentText(index) ?: continue
                    fields.putIfAbsent(name, index)
                }
            }
        }

        fun writeMember(write: LuaNameWrite) {
            val name = write.name
            if (write.value is LuaFunctionBody) {
                fields.remove(name)
                methods[name] = write.declarationElement
            } else {
                methods.remove(name)
                if (write.value == null || write.value.unparenthesized().textMatches("nil")) fields.remove(name)
                else fields[name] = write.declarationElement
            }
        }

        fun exports(): List<PsiModuleExport> = (methods + fields).mapNotNull { (name, declaration) ->
            if (isPublicMemberName(name)) PsiModuleExport.fromPsi(name, declaration) else null
        }
    }

    private inline fun <reified T : PsiElement> PsiElement.child(): T? =
        PsiTreeUtil.getChildOfType(this, T::class.java)
}
