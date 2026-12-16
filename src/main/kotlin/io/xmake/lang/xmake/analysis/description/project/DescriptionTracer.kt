package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaEnvironment
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.scopes.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.scopes.domainState
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

internal class DescriptionTracer(private val placeFile: PsiFile) {
    private val scopeKinds = projectScopeKinds(placeFile)
    private val files = linkedMapOf<VirtualFile, DescriptionSource>()
    private val activeFiles = mutableSetOf<VirtualFile>()
    private val loads = mutableListOf<DescriptionLoadEvent>()
    private val moduleDirectoryAdditions = mutableListOf<ModuleDirectoryAddition>()
    private val globalWrites = mutableListOf<LuaIdentifier>()
    private val environment = LuaEnvironment { _, _ -> globalWrites.asReversed().asSequence() }
    private val globalFunctions = mutableMapOf<LuaIdentifier, FunctionValue>()
    private val shadowedCalls = mutableSetOf<LuaFunctionCall>()

    fun build(rootSource: VirtualFile): DescriptionModel {
        loadFile(rootSource, namespacePath = emptyList())
        return DescriptionModel(
            files = files.values.toList(),
            loads = loads.toList(),
            globalWrites = globalWrites.toList(),
            shadowedCalls = shadowedCalls.toSet(),
            moduleDirectoryAdditions = moduleDirectoryAdditions.toList(),
        )
    }

    private fun loadFile(source: VirtualFile, namespacePath: List<String>?) {
        ProgressManager.checkCanceled()
        if (!source.isValid) return
        val file = files.getOrPut(source) {
            DescriptionSource.read(source, placeFile) ?: return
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

    private sealed interface CallTarget
    private class Builtin(val name: String) : CallTarget
    private class FunctionValue(val owner: LoadExecution, val body: LuaFunctionBody) : CallTarget

    /** A function runs in its defining file, but publishes writes at the caller's outermost call. */
    private class WriteScope(
        private val timeline: MutableList<GlobalWriteCheckpoint>,
        private val outerCallEnd: Int? = null,
        private val visibleUntil: Int? = null,
    ) {
        fun atCall(call: LuaFunctionCall): WriteScope =
            if (outerCallEnd != null) this else WriteScope(timeline, call.textRange.endOffset, visibleUntil)

        // Later arguments run before this body, even though their source offsets are larger.
        fun insideCallback(body: LuaFunctionBody, writeCount: Int): WriteScope {
            if (outerCallEnd != null) return this
            val range = body.textRange
            timeline += GlobalWriteCheckpoint(range.startOffset, writeCount, range.endOffset)
            return WriteScope(timeline, visibleUntil = range.endOffset)
        }

        fun record(element: PsiElement, writeCount: Int) {
            timeline += GlobalWriteCheckpoint(outerCallEnd ?: element.textRange.endOffset, writeCount, visibleUntil)
        }
    }

    private inner class LoadExecution(
        private val file: DescriptionSource,
        private val namespacePath: List<String>?,
        skippedByCycle: Boolean,
    ) {
        private val builtinCallsInPreorder = mutableListOf<LuaFunctionCall>()
        private val timeline = mutableListOf<GlobalWriteCheckpoint>()
        private val activeFunctions = mutableSetOf<LuaFunctionBody>()
        private val localWrites = mutableMapOf<LuaIdentifier, LuaIdentifier>()

        // Register the load before its children. Publish the trace only after all loads return.
        val load = DescriptionLoadEvent(
            file, namespacePath, skippedByCycle, builtinCallsInPreorder, globalWrites.size, timeline,
        )

        fun run() {
            val root = PsiTreeUtil.findChildOfType(file.psi, LuaBlock::class.java) ?: return
            walkChildren(root, WriteScope(timeline))
        }

        private fun walkChildren(parent: PsiElement, scope: WriteScope) {
            for (child in parent.children) walk(child, scope)
        }

        private fun walk(element: PsiElement, scope: WriteScope) {
            when (element) {
                is LuaStatement -> executeStatement(element, scope)
                is LuaFunctionCall -> executeCall(element, scope)
                is LuaFunctionBody -> Unit // Evaluating a function literal creates a value.
                else -> walkChildren(element, scope)
            }
        }

        private fun executeStatement(statement: LuaStatement, scope: WriteScope) {
            ProgressManager.checkCanceled()
            when (val flow = LuaLiteralBranches.of(statement)) {
                LuaLiteralBranches.Unconditional -> {
                    walkChildren(statement, scope)
                    recordWrites(statement, scope)
                }

                is LuaLiteralBranches.If -> {
                    // Lua can evaluate a condition even when no branch is certain to run.
                    for (condition in flow.conditionsEvaluatedOnEveryLoad) walk(condition, scope)
                    flow.blockThatAlwaysRuns?.let { walkChildren(it, scope) }
                }

                LuaLiteralBranches.Uncertain -> Unit
            }
        }

        private fun recordWrites(statement: LuaStatement, scope: WriteScope) {
            for (assignment in file.functions.localWritesOf(statement)) {
                localWrites[assignment.binding] = assignment.write
            }
            val writes = LuaNameVisibility.environmentWrites(statement)
            if (writes.isEmpty()) return
            for (write in writes) {
                globalWrites += write
                file.functions[write]?.let { globalFunctions[write] = FunctionValue(this, it) }
            }
            scope.record(statement, globalWrites.size)
        }

        private fun functionValue(binding: LuaIdentifier): FunctionValue? {
            globalFunctions[binding]?.let { return it }
            val write = localWrites[binding] ?: binding
            return file.functions[write]?.let { FunctionValue(this, it) }
        }

        private fun resolveCallee(call: LuaFunctionCall): CallTarget? {
            val identifier = call.calledFunction ?: return null
            if (LuaIdentifierRoles.isMemberName(identifier)) return null
            val binding = LuaNameVisibility.resolveBinding(identifier, environment)
            if (binding != null) {
                // Even an unknown or non-callable value hides the builtin.
                shadowedCalls += call
                return functionValue(binding)
            }
            if (!call.isXMakeCallCandidate()) return null
            builtinCallsInPreorder += call
            return Builtin(identifier.name)
        }

        private fun executeCall(call: LuaFunctionCall, scope: WriteScope) {
            // Capture the callee before argument evaluation can replace it.
            val target = resolveCallee(call)
            if (target is Builtin && opensDescriptionScope(call, target.name)) {
                executeScopeEntry(call, scope)
                return
            }

            walkChildren(call, scope)
            when (target) {
                is FunctionValue -> target.owner.invoke(target.body, scope.atCall(call))
                is Builtin -> when (target.name) {
                    in IncludeCall.names -> executeInclude(call, scope)
                    "add_moduledirs", "add_toolchaindirs" ->
                        moduleDirectoryAdditions += ModuleDirectoryAddition(file.virtualFile, call)
                }
                null -> Unit
            }
        }

        private fun executeInclude(call: LuaFunctionCall, scope: WriteScope) {
            val paths = IncludePathResolver.resolveBuiltin(call, file.virtualFile) ?: return
            val local = call.domainState().primaryScope.root.localNamespacePath()
            val namespace = if (namespacePath == null || local == null) null else namespacePath + local
            for (path in paths) {
                for (source in path.files) loadFile(source, namespace)
            }
            // All writes from the included files become visible together in the caller.
            scope.record(call, globalWrites.size)
        }

        private fun opensDescriptionScope(call: LuaFunctionCall, name: String): Boolean =
            when (val entry = DescriptionScopeCallClassifier.classify(name, scopeKinds)) {
                DescriptionScopeCall.NamespaceEntry -> true
                is DescriptionScopeCall.ConfigurationEntry ->
                    ConfigurationEntryCallParser.parse(entry, name, call).opensScope
                else -> false
            }

        /** All arguments are evaluated, but only argument two can run as a description callback. */
        private fun executeScopeEntry(call: LuaFunctionCall, scope: WriteScope) {
            val arguments = call.arguments
            arguments.firstOrNull()?.let { walk(it, scope) }
            val argument = arguments.getOrNull(1) ?: return

            // Capture a named callback now, before later arguments can rebind it.
            val inlineBody = if (LuaCallArgumentShapes.argumentKind(call, 1) == LuaCallArgumentKind.FUNCTION) {
                PsiTreeUtil.findChildOfType(argument, LuaFunctionBody::class.java)
            } else null
            val callback = namedCallback(argument)
            for (index in 1 until arguments.size) walk(arguments[index], scope)

            when {
                inlineBody != null -> {
                    invoke(inlineBody, scope.insideCallback(inlineBody, globalWrites.size))
                    scope.record(call, globalWrites.size)
                }
                callback != null -> callback.owner.invoke(callback.body, scope.atCall(call))
            }
        }

        private fun namedCallback(argument: PsiElement): FunctionValue? {
            val name = LuaPsiVisibleLeaves.firstWithin(argument) as? LuaIdentifier ?: return null
            if (!LuaPsiVisibleLeaves.isOnlyWithin(argument, name)) return null
            val binding = LuaNameVisibility.resolveBinding(name, environment) ?: return null
            return functionValue(binding)
        }

        private fun invoke(body: LuaFunctionBody, scope: WriteScope) {
            if (!activeFunctions.add(body)) return
            try {
                val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
                // Each invocation starts with fresh locals. Writes to captured outer bindings persist.
                localWrites.keys.removeIf { PsiTreeUtil.isAncestor(body, it, true) }
                walkChildren(block, scope)
            } finally {
                activeFunctions.remove(body)
            }
        }
    }
}
