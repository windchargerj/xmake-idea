package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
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
import io.xmake.lang.lua.psi.LuaLexicalNameResolver
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.context.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.context.XMakeCallbackRole
import io.xmake.lang.xmake.analysis.context.XMakeCallbackRoles
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.analysis.lookup.projectScopeKinds
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeFileType

internal fun traceDescription(
    project: Project,
    placeFile: PsiFile,
    rootSource: VirtualFile,
): DescriptionExecutionTrace = DescriptionTracer(project, placeFile).build(rootSource)

private class DescriptionTracer(
    private val project: Project,
    private val placeFile: PsiFile,
) {
    private val scopeKinds = projectScopeKinds(project)
    private val files = linkedMapOf<VirtualFile, DescriptionSource>()
    private val activeFiles = mutableSetOf<VirtualFile>()
    private val loads = mutableListOf<DescriptionLoadEvent>()
    private val calls = mutableListOf<DescriptionCallEvent>()
    private val globalWrites = mutableListOf<GlobalWriteEvent>()

    fun build(rootSource: VirtualFile): DescriptionExecutionTrace {
        loadFile(rootSource, namespacePath = emptyList())
        return DescriptionExecutionTrace(
            files = files.values.toList(),
            loads = loads.toList(),
            globalWrites = globalWrites.toList(),
            executedCalls = calls.toList(),
        )
    }

    private fun loadFile(
        source: VirtualFile,
        namespacePath: List<String>?,
        parent: DescriptionLoadEvent? = null,
        includeSite: IncludeSite? = null,
    ) {
        ProgressManager.checkCanceled()
        if (!source.isValid) return
        val file = files.getOrPut(source) {
            val psi = readDescriptionPsi(project, source, placeFile) ?: return
            DescriptionSource(source, psi, files.size, includeSite)
        }

        // Register the load before following includes. Only this execution fills its timeline,
        // and the trace is published after every load has returned.
        val timeline = mutableListOf<GlobalWriteCheckpoint>()
        val load = DescriptionLoadEvent(
            index = loads.size,
            file = file,
            parent = parent,
            includeSite = includeSite,
            namespacePath = namespacePath,
            entryEvent = globalWrites.size,
            timeline = timeline,
        )
        loads += load

        // A cycle still records the include. A later sibling can expand the same file again.
        if (!activeFiles.add(source)) return
        try {
            LoadExecution(load, timeline).run()
        } finally {
            activeFiles.remove(source)
        }
    }

    /** Writes inside a named function become visible at the outer call site, even on nested calls. */
    private data class ExecutionScope(val domain: DomainKind, val callEndOffset: Int? = null) {
        fun atCall(call: LuaFunctionCall, domain: DomainKind = this.domain): ExecutionScope =
            ExecutionScope(domain, endOffsetOf(call))

        fun checkpointAfter(element: PsiElement, writeCount: Int): GlobalWriteCheckpoint =
            GlobalWriteCheckpoint(endOffsetOf(element), writeCount)

        private fun endOffsetOf(element: PsiElement): Int = callEndOffset ?: element.textRange.endOffset
    }

    private inner class LoadExecution(
        private val load: DescriptionLoadEvent,
        private val timeline: MutableList<GlobalWriteCheckpoint>,
    ) {
        private val file = load.file
        private val functions = functionBodiesOf(file.psi)
        private val activeFunctions = mutableSetOf<LuaFunctionBody>()

        fun run() {
            val root = PsiTreeUtil.findChildOfType(file.psi, LuaBlock::class.java) ?: return
            walkChildren(root, ExecutionScope(DomainKind.DESCRIPTION))
        }

        private fun walkChildren(parent: PsiElement, scope: ExecutionScope) {
            for (child in parent.children) walk(child, scope)
        }

        private fun walk(element: PsiElement, scope: ExecutionScope) {
            when (element) {
                is LuaStatement -> executeStatement(element, scope)
                is LuaFunctionCall -> executeCall(element, scope)
                is LuaFunctionBody -> executeInlineCallback(element, scope)
                else -> walkChildren(element, scope)
            }
        }

        private fun executeStatement(statement: LuaStatement, scope: ExecutionScope) {
            ProgressManager.checkCanceled()
            when (val flow = LuaLiteralBranches.of(statement)) {
                LuaLiteralBranches.Unconditional -> {
                    walkChildren(statement, scope)
                    recordGlobalWrite(statement, scope)
                }

                is LuaLiteralBranches.If -> {
                    // Lua can evaluate a condition even when no branch is certain to run.
                    for (condition in flow.conditionsEvaluatedOnEveryLoad) walk(condition, scope)
                    flow.blockThatAlwaysRuns?.let { walkChildren(it, scope) }
                }

                LuaLiteralBranches.Uncertain -> Unit
            }
        }

        private fun recordGlobalWrite(statement: LuaStatement, scope: ExecutionScope) {
            val identifier = DescriptionGlobals.writeOf(statement) ?: return
            val declaration = DescriptionGlobalDeclaration(identifier.text, identifier, globalWrites.size + 1)
            globalWrites += GlobalWriteEvent(file, declaration)
            timeline += scope.checkpointAfter(statement, globalWrites.size)
        }

        private fun executeCall(call: LuaFunctionCall, scope: ExecutionScope) {
            // Record the outer call first. Its arguments and inline callbacks run before its effects.
            calls += DescriptionCallEvent(load, call, scope.domain)
            walkChildren(call, scope)

            if (call.calleeName in DESCRIPTION_INCLUDE_CALL_NAMES) executeInclude(call, scope)
            executeNamedFunction(call, scope)
            executeNamedCallback(call, scope)
        }

        private fun executeInclude(call: LuaFunctionCall, scope: ExecutionScope) {
            val paths = IncludePathResolver.resolve(call, file.virtualFile) ?: return
            val local = call.domainState().root.localNamespacePath()
            val inherited = load.namespacePath
            val namespace = if (inherited == null || local == null) null else inherited + local
            val includeSite = IncludeSite(file.virtualFile, call.textRange.startOffset, call.textRange.endOffset)
            for (path in paths) {
                for (source in path.files) loadFile(source, namespace, load, includeSite)
            }
            // All writes from the included files become visible together in the caller.
            timeline += scope.checkpointAfter(call, globalWrites.size)
        }

        private fun executeInlineCallback(body: LuaFunctionBody, scope: ExecutionScope) {
            // Script hooks run later in a sandbox. Ordinary functions need a resolved call site.
            val role = XMakeCallbackRoles.of(body, scopeKinds) as? XMakeCallbackRole.DescriptionBody ?: return
            val domain = when (val current = body.domainState().domain) {
                DomainKind.DESCRIPTION, DomainKind.CONFIGURATION -> current
                else -> if (role.scopeKind == null) DomainKind.DESCRIPTION else DomainKind.CONFIGURATION
            }
            val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
            walkChildren(block, scope.copy(domain = domain))
        }

        private fun executeNamedFunction(call: LuaFunctionCall, scope: ExecutionScope) {
            if (scope.domain == DomainKind.SCRIPT || scope.domain == DomainKind.UNKNOWN) return
            val callee = call.calledFunction ?: return
            val body = functionBodyOf(callee) ?: return
            invoke(body, scope.atCall(call))
        }

        /** Only the second argument of a scope entry can run as a named description callback. */
        private fun executeNamedCallback(call: LuaFunctionCall, scope: ExecutionScope) {
            val argument = call.arguments.getOrNull(1) ?: return
            val identifier = PsiTreeUtil.findChildrenOfType(argument, LuaIdentifier::class.java)
                .singleOrNull()
                ?.takeIf { argument.text.trim() == it.text }
                ?: return
            val body = functionBodyOf(identifier) ?: return
            val domain = callbackDomain(call) ?: return
            invoke(body, scope.atCall(call, domain))
        }

        private fun callbackDomain(call: LuaFunctionCall): DomainKind? {
            if (!call.isXMakeCallCandidate()) return null
            val name = call.calleeName ?: return null
            return when (val entry = DescriptionScopeCallClassifier.classify(name, scopeKinds)) {
                DescriptionScopeCall.NamespaceEntry -> DomainKind.DESCRIPTION
                is DescriptionScopeCall.ConfigurationEntry -> {
                    val configuration = ConfigurationEntryCallParser.parse(entry, name, call)
                    if (configuration.opensScope) DomainKind.CONFIGURATION else null
                }
                else -> null
            }
        }

        private fun invoke(body: LuaFunctionBody, scope: ExecutionScope) {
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
            val declaration = LuaNameVisibility.resolveBinding(name, includeEnvironment = false)
                ?: globalFunctionDeclaration(name)
                ?: return null
            return functions[declaration]
        }

        private fun globalFunctionDeclaration(callName: LuaIdentifier): LuaIdentifier? {
            val visible = LuaLexicalNameResolver.findVisibleLexicalDeclaration(callName, callName.text, callName.textOffset)
            if (visible != null) return null

            return PsiTreeUtil.findChildrenOfType(file.psi, LuaFunctionName::class.java)
                .firstNotNullOfOrNull { function ->
                    PsiTreeUtil.findChildrenOfType(function, LuaIdentifier::class.java)
                        .singleOrNull()
                        ?.takeIf { it.text == callName.text && it.textOffset <= callName.textOffset }
                }
        }
    }
}

/** Reuse the editor PSI for unsaved changes and parse plain Lua includes as Xmake on demand. */
internal fun readDescriptionPsi(project: Project, source: VirtualFile, placeFile: PsiFile): PsiFile? =
    when {
        source == placeFile.virtualFile -> placeFile
        !source.name.endsWith(".lua") -> null
        else -> PsiManager.getInstance(project).findFile(source) as? XMakeFile
            ?: PsiFileFactory.getInstance(project)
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
