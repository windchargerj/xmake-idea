package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.context.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.context.XMakeCallbackRole
import io.xmake.lang.xmake.analysis.context.XMakeCallbackRoles
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.shared.XMAKE_LUA_FILE_NAME

internal fun traceDescription(placeFile: PsiFile, rootSource: VirtualFile): DescriptionExecutionTrace =
    DescriptionTracer(placeFile).build(rootSource)

private class DescriptionTracer(private val placeFile: PsiFile) {
    private val scopeKinds = projectScopeKinds(placeFile)
    private val files = linkedMapOf<VirtualFile, DescriptionSource>()
    private val activeFiles = mutableSetOf<VirtualFile>()
    private val loads = mutableListOf<DescriptionLoadEvent>()
    private val moduleDirectoryAdditions = mutableListOf<ModuleDirectoryAddition>()
    private val globalWrites = mutableListOf<GlobalWriteEvent>()

    fun build(rootSource: VirtualFile): DescriptionExecutionTrace {
        loadFile(rootSource, namespacePath = emptyList())
        return DescriptionExecutionTrace(
            files = files.values.toList(),
            loads = loads.toList(),
            globalWrites = globalWrites.toList(),
            moduleDirectoryAdditions = moduleDirectoryAdditions.toList(),
        )
    }

    private fun loadFile(source: VirtualFile, namespacePath: List<String>?) {
        ProgressManager.checkCanceled()
        if (!source.isValid) return
        val file = files.getOrPut(source) {
            val psi = readDescriptionPsi(source, placeFile) ?: return
            DescriptionSource(source, psi)
        }

        val skippedByCycle = !activeFiles.add(source)
        val execution = LoadExecution(file, namespacePath, skippedByCycle)
        loads += execution.load

        // A cycle still records the include. A later sibling can expand the same file again.
        if (skippedByCycle) return
        try {
            execution.run()
        } finally {
            activeFiles.remove(source)
        }
    }

    /** Writes inside a named function become visible at the outer call site, even on nested calls. */
    private class WriteScope(private val outerCallEnd: Int? = null) {
        fun atCall(call: LuaFunctionCall): WriteScope = WriteScope(endOffsetOf(call))

        fun checkpointAfter(element: PsiElement, writeCount: Int): GlobalWriteCheckpoint =
            GlobalWriteCheckpoint(endOffsetOf(element), writeCount)

        private fun endOffsetOf(element: PsiElement): Int = outerCallEnd ?: element.textRange.endOffset
    }

    private inner class LoadExecution(
        private val file: DescriptionSource,
        private val namespacePath: List<String>?,
        skippedByCycle: Boolean,
    ) {
        private val callsInPreorder = mutableListOf<LuaFunctionCall>()
        private val timeline = mutableListOf<GlobalWriteCheckpoint>()

        // Register the load before its children. Publish the trace only after all loads return.
        val load = DescriptionLoadEvent(file, namespacePath, skippedByCycle, callsInPreorder, globalWrites.size, timeline)

        private val functions by lazy { functionBodiesOf(file.psi) }
        private val activeFunctions = mutableSetOf<LuaFunctionBody>()

        fun run() {
            val root = PsiTreeUtil.findChildOfType(file.psi, LuaBlock::class.java) ?: return
            walkChildren(root, WriteScope())
        }

        private fun walkChildren(parent: PsiElement, scope: WriteScope) {
            for (child in parent.children) walk(child, scope)
        }

        private fun walk(element: PsiElement, scope: WriteScope) {
            when (element) {
                is LuaStatement -> executeStatement(element, scope)
                is LuaFunctionCall -> executeCall(element, scope)
                is LuaFunctionBody -> executeInlineCallback(element, scope)
                else -> walkChildren(element, scope)
            }
        }

        private fun executeStatement(statement: LuaStatement, scope: WriteScope) {
            ProgressManager.checkCanceled()
            when (val flow = LuaLiteralBranches.of(statement)) {
                LuaLiteralBranches.Unconditional -> {
                    walkChildren(statement, scope)
                    recordGlobalWrites(statement, scope)
                }

                is LuaLiteralBranches.If -> {
                    // Lua can evaluate a condition even when no branch is certain to run.
                    for (condition in flow.conditionsEvaluatedOnEveryLoad) walk(condition, scope)
                    flow.blockThatAlwaysRuns?.let { walkChildren(it, scope) }
                }

                LuaLiteralBranches.Uncertain -> Unit
            }
        }

        private fun recordGlobalWrites(statement: LuaStatement, scope: WriteScope) {
            val writes = LuaNameVisibility.environmentWrites(statement)
            if (writes.isEmpty()) return
            for (identifier in writes) globalWrites += GlobalWriteEvent(file, identifier)
            timeline += scope.checkpointAfter(statement, globalWrites.size)
        }

        private fun executeCall(call: LuaFunctionCall, scope: WriteScope) {
            callsInPreorder += call
            walkChildren(call, scope)

            // Arguments and inline callbacks can themselves load files or change the environment.
            when (call.calleeName) {
                in DESCRIPTION_INCLUDE_CALL_NAMES -> executeInclude(call, scope)
                "add_moduledirs", "add_toolchaindirs" -> if (call.isXMakeCallCandidate()) {
                    moduleDirectoryAdditions += ModuleDirectoryAddition(file.virtualFile, call)
                }
            }
            executeNamedFunction(call, scope)
            executeNamedCallback(call, scope)
        }

        private fun executeInclude(call: LuaFunctionCall, scope: WriteScope) {
            val paths = IncludePathResolver.resolve(call, file.virtualFile) ?: return
            val local = call.domainState().root.localNamespacePath()
            val namespace = if (namespacePath == null || local == null) null else namespacePath + local
            for (path in paths) {
                for (source in path.files) loadFile(source, namespace)
            }
            // All writes from the included files become visible together in the caller.
            timeline += scope.checkpointAfter(call, globalWrites.size)
        }

        private fun executeInlineCallback(body: LuaFunctionBody, scope: WriteScope) {
            // Script hooks run later in a sandbox. Ordinary functions need a resolved call site.
            if (XMakeCallbackRoles.of(body, scopeKinds) !is XMakeCallbackRole.DescriptionBody) return
            val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
            walkChildren(block, scope)
        }

        private fun executeNamedFunction(call: LuaFunctionCall, scope: WriteScope) {
            val callee = call.calledFunction ?: return
            val body = functionBodyOf(callee) ?: return
            invoke(body, scope.atCall(call))
        }

        /** Only the second argument of a scope entry can run as a named description callback. */
        private fun executeNamedCallback(call: LuaFunctionCall, scope: WriteScope) {
            val argument = call.arguments.getOrNull(1) ?: return
            val identifier = PsiTreeUtil.findChildrenOfType(argument, LuaIdentifier::class.java)
                .singleOrNull()
                ?.takeIf { argument.text.trim() == it.text }
                ?: return
            val body = functionBodyOf(identifier) ?: return
            if (opensDescriptionScope(call)) invoke(body, scope.atCall(call))
        }

        private fun opensDescriptionScope(call: LuaFunctionCall): Boolean {
            if (!call.isXMakeCallCandidate()) return false
            val name = call.calleeName ?: return false
            return when (val entry = DescriptionScopeCallClassifier.classify(name, scopeKinds)) {
                DescriptionScopeCall.NamespaceEntry -> true
                is DescriptionScopeCall.ConfigurationEntry ->
                    ConfigurationEntryCallParser.parse(entry, name, call).opensScope
                else -> false
            }
        }

        private fun invoke(body: LuaFunctionBody, scope: WriteScope) {
            if (!activeFunctions.add(body)) return
            try {
                val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
                walkChildren(block, scope)
            } finally {
                activeFunctions.remove(body)
            }
        }

        private fun functionBodyOf(name: LuaIdentifier): LuaFunctionBody? {
            if (LuaIdentifierRoles.isMemberName(name)) return null
            val declaration = LuaNameVisibility.resolveBinding(name, environment = null)
                ?: globalWrites.lastOrNull { it.identifier.name == name.name }?.identifier
                ?: return null
            return functions[declaration]
        }
    }
}

/** Reuse the editor PSI for unsaved changes and parse plain Lua includes as Xmake on demand. */
private fun readDescriptionPsi(source: VirtualFile, placeFile: PsiFile): PsiFile? =
    when {
        source == placeFile.virtualFile -> placeFile
        !source.name.endsWith(".lua") -> null
        else -> PsiManager.getInstance(placeFile.project).findFile(source) as? XMakeFile
            ?: PsiFileFactory.getInstance(placeFile.project)
                .createFileFromText(XMAKE_LUA_FILE_NAME, XMakeFileType.INSTANCE, VfsUtilCore.loadText(source))
    }

/** The body of each named function a call or callback argument can resolve to. */
private fun functionBodiesOf(psi: PsiFile): Map<PsiElement, LuaFunctionBody> =
    buildMap {
        PsiTreeUtil.findChildrenOfType(psi, LuaFunctionBody::class.java).forEach { body ->
            localFunctionDeclarationOf(body)?.let { declaration -> put(declaration, body) }
            globalFunctionDeclarationOf(body)?.let { declaration -> put(declaration, body) }
        }
    }

private fun localFunctionDeclarationOf(body: LuaFunctionBody): LuaIdentifier? {
    val statement = PsiTreeUtil.getParentOfType(body, LuaStatement::class.java, false) ?: return null
    if (LuaIdentifierRoles.isLocalFunctionDeclaration(statement)) {
        return statement.children.filterIsInstance<LuaIdentifier>().singleOrNull()
    }

    if (LuaPsiVisibleLeaves.firstWithin(statement)?.text != "local") return null
    val value = PsiTreeUtil.findChildOfType(statement, LuaExpressionList::class.java)
        ?.getExpressions()
        ?.singleOrNull()
        ?: return null
    val names = PsiTreeUtil.findChildOfType(statement, LuaAttributeNameList::class.java)
        ?.let { PsiTreeUtil.findChildrenOfType(it, LuaIdentifier::class.java) }
        ?: return null
    if (names.size != 1 || value.textRange != body.parent.textRange) return null
    return names.single()
}

private fun globalFunctionDeclarationOf(body: LuaFunctionBody): LuaIdentifier? {
    val statement = PsiTreeUtil.getParentOfType(body, LuaStatement::class.java, false) ?: return null
    if (LuaPsiVisibleLeaves.firstWithin(statement)?.text != "function") return null
    return PsiTreeUtil.findChildOfType(statement, LuaFunctionName::class.java)
        ?.let { PsiTreeUtil.findChildrenOfType(it, LuaIdentifier::class.java).singleOrNull() }
}
