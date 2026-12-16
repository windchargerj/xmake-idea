package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaAssignmentInitializerShapes
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.lua.psi.shape.LuaFirstIndexShape
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.xmake.analysis.calls.CallBindings
import io.xmake.lang.xmake.analysis.calls.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

internal class DescriptionTracer(private val placeFile: PsiFile) {
    private val scopeKinds = projectScopeKinds(placeFile)
    private val files = linkedMapOf<VirtualFile, DescriptionSource>()
    private val activeFiles = mutableSetOf<VirtualFile>()
    private val loads = mutableListOf<DescriptionLoadEvent>()
    private val moduleDirectoryAdditions = mutableListOf<ModuleDirectoryAddition>()
    private val globalWrites = mutableListOf<LuaIdentifier>()
    private val writeCountAtRead = mutableMapOf<LuaIdentifier, Int>()
    private val latestGlobal = mutableMapOf<String, LuaIdentifier>()
    private val includeOrigins = mutableMapOf<LuaFunctionCall, MutableSet<VirtualFile>>()
    private val globalFunctions = mutableMapOf<LuaIdentifier, FunctionValue>()

    fun build(rootSource: VirtualFile): DescriptionModel {
        loadFile(rootSource, includedBy = null)
        return DescriptionModel(
            files = files.values.toList(),
            loads = loads.toList(),
            globalWrites = globalWrites.toList(),
            writeCountAtRead = writeCountAtRead,
            moduleDirectoryAdditions = moduleDirectoryAdditions.toList(),
            includeOrigins = includeOrigins,
        )
    }

    private fun loadFile(source: VirtualFile, includedBy: ExecutedCall?) {
        ProgressManager.checkCanceled()
        if (!source.isValid) return
        val file = files.getOrPut(source) {
            DescriptionSource.read(source, placeFile) ?: return
        }

        val skippedByCycle = !activeFiles.add(source)
        val execution = LoadExecution(file, includedBy, skippedByCycle)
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
    private class ExecutionContext(
        val execution: DescriptionExecution,
        private val timeline: MutableList<GlobalWriteCheckpoint>,
        private val outerCallEnd: Int? = null,
        private val visibleUntil: Int? = null,
    ) {
        fun enterFunction(load: DescriptionLoadEvent, block: LuaBlock, call: LuaFunctionCall): ExecutionContext {
            val nested = DescriptionExecution(load, block, ExecutedCall(execution, call))
            return ExecutionContext(nested, timeline, outerCallEnd ?: call.textRange.endOffset, visibleUntil)
        }

        // Later arguments run before this body, even though their source offsets are larger.
        fun insideCallback(body: LuaFunctionBody, writeCount: Int): ExecutionContext {
            if (outerCallEnd != null) return this
            val range = body.textRange
            timeline += GlobalWriteCheckpoint(range.startOffset, writeCount, range.endOffset)
            return ExecutionContext(execution, timeline, visibleUntil = range.endOffset)
        }

        fun record(element: PsiElement, writeCount: Int) {
            timeline += GlobalWriteCheckpoint(outerCallEnd ?: element.textRange.endOffset, writeCount, visibleUntil)
        }
    }

    private inner class LoadExecution(
        private val file: DescriptionSource,
        includedBy: ExecutedCall?,
        skippedByCycle: Boolean,
    ) {
        private val calls = mutableMapOf<LuaFunctionCall, CallBindings>()
        private val callers = mutableMapOf<LuaFunctionBody, MutableSet<LuaFunctionCall>>()
        private val builtinCallsInPreorder = mutableListOf<ExecutedCall>()
        private val timeline = mutableListOf<GlobalWriteCheckpoint>()
        private val activeFunctions = mutableSetOf<LuaFunctionBody>()
        private val localWrites = mutableMapOf<LuaIdentifier, LuaIdentifier>()

        // Register the load before its children. Publish the trace only after all loads return.
        val load = DescriptionLoadEvent(
            file, includedBy, DescriptionBindings(calls, callers),
            skippedByCycle, builtinCallsInPreorder, globalWrites.size, timeline,
        )

        fun run() {
            val root = PsiTreeUtil.findChildOfType(file.psi, LuaBlock::class.java) ?: return
            walkChildren(root, ExecutionContext(DescriptionExecution(load, root), timeline))
        }

        private fun walkChildren(parent: PsiElement, scope: ExecutionContext) {
            // Identifiers are leaf PSI. Visit them in the same order as their enclosing expressions.
            var child = parent.firstChild
            while (child != null) {
                walk(child, scope)
                child = child.nextSibling
            }
        }

        private fun walk(element: PsiElement, scope: ExecutionContext) {
            when (element) {
                is LuaStatement -> executeStatement(element, scope)
                is LuaFunctionCall -> executeCall(element, scope)
                is LuaIdentifier -> recordRead(element)
                is LuaFunctionBody -> Unit // Evaluating a function literal creates a value.
                else -> walkChildren(element, scope)
            }
        }

        // The same expression can run many times. Navigation uses its first evaluation,
        // including reads inside a function declared before the value it uses.
        private fun recordRead(name: LuaIdentifier) {
            val readsName = if (LuaIdentifierRoles.isFunctionCall(name)) {
                !LuaIdentifierRoles.isMemberName(name)
            } else {
                LuaIdentifierRoles.isUnresolvedVariableCandidate(name)
            }
            if (readsName) writeCountAtRead.putIfAbsent(name, globalWrites.size)
        }

        private fun executeStatement(statement: LuaStatement, scope: ExecutionContext) {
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

        private fun recordWrites(statement: LuaStatement, scope: ExecutionContext) {
            for (assignment in file.functions.localWritesOf(statement)) {
                localWrites[assignment.binding] = assignment.write
            }
            val writes = LuaNameVisibility.environmentWrites(statement)
            if (writes.isEmpty()) return
            for (write in writes) {
                globalWrites += write
                latestGlobal[write.name] = write
                file.functions[write]?.let { globalFunctions[write] = FunctionValue(this, it) }
            }
            scope.record(statement, globalWrites.size)
        }

        private fun bindingAtRead(name: LuaIdentifier): LuaIdentifier? =
            LuaNameVisibility.resolveBinding(name, environment = null) ?: latestGlobal[name.name]

        private fun functionValue(binding: LuaIdentifier): FunctionValue? {
            globalFunctions[binding]?.let { return it }
            val write = localWrites[binding] ?: binding
            return file.functions[write]?.let { FunctionValue(this, it) }
        }

        private fun ExecutionContext.observe(call: LuaFunctionCall, binding: CallBindings) {
            execution.calls[call] = binding
            calls.merge(call, binding, CallBindings::merge)
        }

        private fun resolveCallee(call: LuaFunctionCall, scope: ExecutionContext): CallTarget? {
            val identifier = call.calledFunction ?: return null
            if (LuaIdentifierRoles.isMemberName(identifier)) return null
            val binding = bindingAtRead(identifier)
            if (binding != null) {
                // Even an unknown or non-callable value hides the builtin.
                scope.observe(call, CallBindings.LUA)
                return functionValue(binding)
            }
            if (!call.isXMakeCallCandidate()) return null
            return Builtin(identifier.name)
        }

        private fun executeCall(call: LuaFunctionCall, scope: ExecutionContext) {
            // Capture the callee before argument evaluation can replace it.
            val target = resolveCallee(call, scope)
            if (target is Builtin) {
                builtinCallsInPreorder += ExecutedCall(scope.execution, call)
                if (opensDescriptionScope(call, target.name)) return executeScopeEntry(call, scope)
                scope.observe(call, CallBindings.BUILTIN)
            }

            walkChildren(call, scope)
            when (target) {
                is FunctionValue -> target.owner.invoke(target.body, scope, call)
                is Builtin -> when (target.name) {
                    in IncludeCall.names -> executeInclude(call, scope)
                    "add_moduledirs", "add_toolchaindirs" ->
                        moduleDirectoryAdditions += ModuleDirectoryAddition(scope.execution.workingFile, call)
                }
                null -> Unit
            }
        }

        private fun executeInclude(call: LuaFunctionCall, scope: ExecutionContext) {
            val origin = scope.execution.workingFile
            includeOrigins.getOrPut(call) { linkedSetOf() } += origin
            val paths = IncludePathResolver.resolveBuiltin(call, origin) ?: return
            val include = ExecutedCall(scope.execution, call)
            for (path in paths) {
                for (source in path.files) loadFile(source, include)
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
        private fun executeScopeEntry(call: LuaFunctionCall, scope: ExecutionContext) {
            // This path visits arguments individually instead of walking the complete call.
            call.calledFunction?.let(::recordRead)
            val arguments = call.arguments
            arguments.firstOrNull()?.let { walk(it, scope) }
            val argument = arguments.getOrNull(1)

            // Capture a named callback now, before later arguments can rebind it.
            val inlineBody = if (LuaCallArgumentShapes.argumentKind(call, 1) == LuaCallArgumentKind.FUNCTION) {
                PsiTreeUtil.findChildOfType(argument, LuaFunctionBody::class.java)
            } else null
            val name = argument?.let(::callbackName)
            val binding = name?.let(::bindingAtRead)
            val callback = binding?.let(::functionValue)
            val outcome = when {
                callback != null -> CallBindings.withCallback(name)
                name != null && call.calleeName != DescriptionScopeCallClassifier.NAMESPACE_ENTRY_NAME -> tableArgument(binding)
                else -> CallBindings.BUILTIN
            }
            scope.observe(call, outcome)
            for (index in 1 until arguments.size) walk(arguments[index], scope)

            when {
                inlineBody != null -> {
                    invoke(inlineBody, scope.insideCallback(inlineBody, globalWrites.size))
                    scope.record(call, globalWrites.size)
                }
                callback != null -> callback.owner.invoke(callback.body, scope, call)
            }
        }

        private fun tableArgument(binding: LuaIdentifier?): CallBindings {
            if (binding == null) return CallBindings.UNCERTAIN
            val write = localWrites[binding] ?: binding
            val value = LuaAssignmentInitializerShapes.initializerExpression(write) ?: return CallBindings.UNCERTAIN
            val table = LuaStaticTableConstructors.table(value) ?: return CallBindings.UNCERTAIN
            return when (LuaStaticTableConstructors.firstIndexShape(table)) {
                LuaFirstIndexShape.NIL -> CallBindings.DICTIONARY
                LuaFirstIndexShape.NON_NIL -> CallBindings.PERSISTENT
                LuaFirstIndexShape.UNKNOWN -> CallBindings.UNCERTAIN
            }
        }

        private fun callbackName(argument: PsiElement): LuaIdentifier? {
            val name = LuaPsiVisibleLeaves.firstWithin(argument) as? LuaIdentifier ?: return null
            return name.takeIf { LuaPsiVisibleLeaves.isOnlyWithin(argument, it) }
        }

        private fun invoke(body: LuaFunctionBody, scope: ExecutionContext, caller: LuaFunctionCall? = null) {
            if (caller != null) callers.getOrPut(body) { mutableSetOf() } += caller
            if (!activeFunctions.add(body)) return
            try {
                val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
                // Each invocation starts with fresh locals. Writes to captured outer bindings persist.
                localWrites.keys.removeIf { PsiTreeUtil.isAncestor(body, it, true) }
                val context = if (caller == null) scope else scope.enterFunction(load, block, caller)
                walkChildren(block, context)
            } finally {
                activeFunctions.remove(body)
            }
        }
    }
}
