package io.xmake.lang.xmake.analysis.modules

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.calls.LuaFunctionDeclarationScan
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaReturnStatement
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.LuaVariableDefinition
import io.xmake.lang.lua.psi.LuaVariableList
import io.xmake.lang.lua.psi.shape.LuaAssignmentInitializerShapes
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors

/** The core loader takes the first result of the chunk. A return inside a function belongs
 * to that function, while a conditional exit from the chunk makes its result uncertain. */
internal object ReturnedModuleTable {
    fun members(file: PsiFile, scan: LuaFunctionDeclarationScan): List<PsiModuleExport> {
        val exit = PsiTreeUtil.findChildrenOfType(file, LuaReturnStatement::class.java)
            .singleOrNull { it.outsideFunction() } ?: return emptyList()
        if (!exit.atTopLevel() || PsiTreeUtil.findChildOfType(file, PsiErrorElement::class.java) != null) return emptyList()
        val result = exit.child<LuaExpressionList>()?.getExpressions()?.firstOrNull() ?: return emptyList()

        val tables = mutableMapOf<String, Table>()
        val functions = scan.declarations.associateBy { it.statement }
        for (statement in scan.statements) {
            if (!statement.outsideFunction()) continue
            val topLevel = statement.atTopLevel()
            val function = functions[statement]
            if (function != null) {
                val owner = function.path.first()
                if (function.path.size == 1 && (topLevel || !function.isLocalFunction)) tables.remove(owner)
                if (topLevel && function.path.size == 2) {
                    tables[owner]?.methods?.putIfAbsent(function.name, function.declarationElement)
                }
                continue
            }

            val locals = statement.child<LuaAttributeNameList>()
            if (topLevel && locals != null) {
                val bindings = locals.children.filterIsInstance<LuaIdentifier>().associate { local ->
                    val value = LuaAssignmentInitializerShapes.initializerExpression(local)
                    local.name to value?.let { tableValue(it, tables, local.name) }
                }
                for ((name, table) in bindings) {
                    if (table == null) tables.remove(name) else tables[name] = table
                }
            }

            val targets = statement.child<LuaVariableList>()?.children?.filterIsInstance<LuaVariableDefinition>() ?: continue
            for (target in targets) {
                val owner = LuaPsiVisibleLeaves.firstWithin(target) as? LuaIdentifier ?: continue
                val table = tables[owner.name] ?: continue
                if (LuaIdentifierRoles.isAssignmentTarget(owner)) {
                    tables.remove(owner.name)
                } else if (topLevel && targets.size == 1) {
                    val member = directMember(target, owner) ?: continue
                    table.fields.putIfAbsent(member.name, member)
                }
            }
        }
        return tableValue(result, tables)?.exports().orEmpty()
    }

    private fun PsiElement.outsideFunction() = PsiTreeUtil.getParentOfType(this, LuaFunctionBody::class.java) == null

    private fun PsiElement.atTopLevel() = parent is LuaChunk || (parent is LuaBlock && parent.parent is LuaChunk)

    private fun directMember(target: PsiElement, owner: LuaIdentifier): LuaIdentifier? {
        val dot = LuaPsiVisibleLeaves.nextWithin(owner, target)?.takeIf { it.text == "." } ?: return null
        val member = LuaPsiVisibleLeaves.nextWithin(dot, target) as? LuaIdentifier ?: return null
        return member.takeIf { LuaPsiVisibleLeaves.nextWithin(it, target) == null }
    }

    private fun tableValue(value: PsiElement, tables: Map<String, Table>, localName: String? = null): Table? {
        val expression = unparenthesized(value)
        LuaDirectExpressionShapes.identifierExpression(expression)?.let { return tables[it.name] }
        LuaStaticTableConstructors.table(expression)?.let { return Table(it) }

        // Xmake core commonly uses local M = M or {}.
        val operands = expression.children.filterIsInstance<LuaExpression>()
        if (localName != null && operands.size == 2 && PsiTreeUtil.prevVisibleLeaf(operands.last())?.text == "or") {
            if (LuaDirectExpressionShapes.identifierExpression(operands.first())?.name != localName) return null
            return LuaStaticTableConstructors.table(operands.last())?.let(::Table)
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

    private tailrec fun unparenthesized(expression: PsiElement): PsiElement {
        val prefix = expression.firstChild ?: return expression
        if (prefix.firstChild?.text != "(" || prefix.lastChild?.text != ")") return expression
        return unparenthesized(prefix.child<LuaExpression>() ?: return expression)
    }

    private class Table(constructor: LuaTableConstructor) {
        val methods = linkedMapOf<String, PsiElement?>()
        val fields = linkedMapOf<String, PsiElement>()

        init {
            for (field in constructor.child<LuaFieldList>()?.children.orEmpty()) {
                val key = field.firstChild ?: continue
                if (key is LuaIdentifier && LuaIdentifierRoles.isTableKey(key)) {
                    fields.putIfAbsent(key.name, key)
                } else if (key.text == "[") {
                    val index = field.child<LuaExpression>() ?: continue
                    val name = LuaStaticStringLiterals.exactUnescapedStaticContentText(index) ?: continue
                    fields.putIfAbsent(name, index)
                }
            }
        }

        // Prefer the function declaration as the navigation target when a field is also assigned.
        fun exports(): List<PsiModuleExport> = (methods.keys + fields.keys).filter(::isPublicMemberName).map { name ->
            val declaration = methods[name] ?: fields[name]
            declaration?.let { PsiModuleExport.fromPsi(name, it) } ?: PsiModuleExport.detached(name)
        }
    }

    private inline fun <reified T : PsiElement> PsiElement.child(): T? =
        PsiTreeUtil.getChildOfType(this, T::class.java)
}
