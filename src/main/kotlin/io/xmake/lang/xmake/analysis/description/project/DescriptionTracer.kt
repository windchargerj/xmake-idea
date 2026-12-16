package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.analysis.LuaWrites
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.lua.psi.shape.directFunctionBody
import io.xmake.lang.lua.psi.shape.unparenthesized
import io.xmake.lang.xmake.analysis.calls.CallBindings
import io.xmake.lang.xmake.analysis.calls.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.BodyShape

internal class DescriptionTracer(private val placeFile: PsiFile) {
    private val scopeKinds = projectScopeKinds(placeFile)
    private val sources = linkedMapOf<VirtualFile, DescriptionSource>()
    private val activeFiles = mutableSetOf<VirtualFile>()
    private val loads = mutableListOf<FileLoad>()
    private val moduleDirectoryAdditions = mutableListOf<ModuleDirectoryAddition>()
    private val globalWrites = mutableListOf<LuaIdentifier>()
    private val writeCountAtRead = mutableMapOf<LuaIdentifier, Int>()
    private val latestGlobal = mutableMapOf<String, LuaIdentifier>()
    private val includeOrigins = mutableMapOf<LuaFunctionCall, MutableSet<VirtualFile>>()
    private val globalFunctions = mutableMapOf<LuaIdentifier, FunctionValue>()

    fun build(rootSource: VirtualFile): DescriptionModel {
        loadFile(rootSource, InvocationEntry.RootFile)
        return DescriptionModel(
            files = sources.values.toList(),
            loads = loads.toList(),
            globalWrites = globalWrites.toList(),
            writeCountAtRead = writeCountAtRead,
            moduleDirectoryAdditions = moduleDirectoryAdditions.toList(),
            includeOrigins = includeOrigins,
        )
    }

    private fun loadFile(file: VirtualFile, entry: InvocationEntry.File) {
        ProgressManager.checkCanceled()
        if (!file.isValid) return
        val source = sources.getOrPut(file) {
            DescriptionSource.read(file, placeFile) ?: return
        }

        val skippedByCycle = !activeFiles.add(file)
        val tracer = FileLoadTracer(source, entry, skippedByCycle)
        loads += tracer.load
        if (skippedByCycle) return
        try {
            tracer.run()
        } finally {
            activeFiles.remove(file)
        }
    }

    private sealed interface CallTarget
    private class Builtin(val name: String) : CallTarget
    private class FunctionValue(val owner: FileLoadTracer, val body: LuaFunctionBody) : CallTarget

    /** A function changes lexical load but keeps the caller's directory and write timeline. */
    private class TraceCursor(
        private val workingLoad: FileLoadTracer,
        block: LuaBlock,
        definingLoad: FileLoad = workingLoad.load,
        entry: InvocationEntry = definingLoad.entry,
        private val outerCallEnd: Int? = null,
        private var callbackEnd: Int? = null,
    ) {
        val workingFile: VirtualFile get() = workingLoad.load.virtualFile
        val invocationCalls = mutableMapOf<LuaFunctionCall, CallBindings>()
        val invocation = BlockInvocation(definingLoad, block, entry, DescriptionBindings(invocationCalls))

        fun enterFunction(caller: CallOccurrence, definingLoad: FileLoad, block: LuaBlock) =
            TraceCursor(
                workingLoad, block, definingLoad,
                entry = InvocationEntry.Function(caller),
                outerCallEnd = outerCallEnd ?: caller.site.textRange.endOffset,
                callbackEnd = callbackEnd,
            )

        // Later arguments run before this body, even though their source offsets are larger.
        inline fun insideCallback(body: LuaFunctionBody, writeCount: Int, run: () -> Unit) {
            if (outerCallEnd != null) return run()
            val range = body.textRange
            val previousEnd = callbackEnd
            callbackEnd = range.endOffset
            workingLoad.checkpoints += GlobalWriteCheckpoint(range.startOffset, writeCount, callbackEnd)
            try {
                run()
            } finally {
                callbackEnd = previousEnd
            }
        }

        fun publishWrites(element: PsiElement, writeCount: Int) {
            val visibleFrom = outerCallEnd ?: element.textRange.endOffset
            workingLoad.checkpoints += GlobalWriteCheckpoint(visibleFrom, writeCount, callbackEnd)
        }
    }

    private inner class FileLoadTracer(
        private val source: DescriptionSource,
        entry: InvocationEntry.File,
        skippedByCycle: Boolean,
    ) {
        private val editorCalls = mutableMapOf<LuaFunctionCall, CallBindings>()
        private val callers = mutableMapOf<LuaFunctionBody, MutableSet<LuaFunctionCall>>()
        private val builtinCallsInPreorder = mutableListOf<CallOccurrence>()
        val checkpoints = mutableListOf<GlobalWriteCheckpoint>()
        private val activeFunctions = mutableSetOf<LuaFunctionBody>()
        private val localWrites = mutableMapOf<LuaIdentifier, LuaIdentifier>()

        // Register the load before its children. Publish the trace only after all loads return.
        val load = FileLoad(
            source, entry, skippedByCycle,
            editorBindings = DescriptionBindings(editorCalls, callers),
            builtinCallsInPreorder = builtinCallsInPreorder,
            writesAtEntry = globalWrites.size,
            checkpoints = checkpoints,
        )

        fun run() {
            val root = PsiTreeUtil.findChildOfType(source.psi, LuaBlock::class.java) ?: return
            walkChildren(root, TraceCursor(this, root))
        }

        private fun walkChildren(parent: PsiElement, cursor: TraceCursor) {
            // Identifiers are leaf PSI. Visit them in the same order as their enclosing expressions.
            var child = parent.firstChild
            while (child != null) {
                walk(child, cursor)
                child = child.nextSibling
            }
        }

        private fun walk(element: PsiElement, cursor: TraceCursor) {
            when (element) {
                is LuaStatement -> executeStatement(element, cursor)
                is LuaFunctionCall -> cursor.executeCall(element)
                is LuaIdentifier -> recordRead(element)
                is LuaFunctionBody -> Unit // Evaluating a function literal creates a value.
                else -> walkChildren(element, cursor)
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

        private fun executeStatement(statement: LuaStatement, cursor: TraceCursor) {
            ProgressManager.checkCanceled()
            when (val flow = LuaLiteralBranches.of(statement)) {
                LuaLiteralBranches.Unconditional -> {
                    walkChildren(statement, cursor)
                    recordWrites(statement, cursor)
                }

                is LuaLiteralBranches.If -> {
                    // Lua can evaluate a condition even when no branch is certain to run.
                    for (condition in flow.conditionsEvaluatedOnEveryLoad) walk(condition, cursor)
                    flow.blockThatAlwaysRuns?.let { walkChildren(it, cursor) }
                }

                LuaLiteralBranches.Uncertain -> Unit
            }
        }

        private fun recordWrites(statement: LuaStatement, cursor: TraceCursor) {
            for (assignment in source.functions.localWritesOf(statement)) {
                localWrites[assignment.binding] = assignment.write
            }
            val writes = LuaNameVisibility.environmentWrites(statement)
            if (writes.isEmpty()) return
            for (write in writes) {
                globalWrites += write
                latestGlobal[write.name] = write
                source.functions[write]?.let { globalFunctions[write] = FunctionValue(this, it) }
            }
            cursor.publishWrites(statement, globalWrites.size)
        }

        private fun bindingAtRead(name: LuaIdentifier): LuaIdentifier? =
            LuaNameVisibility.resolveBinding(name, environment = null) ?: latestGlobal[name.name]

        private fun functionValue(binding: LuaIdentifier): FunctionValue? {
            globalFunctions[binding]?.let { return it }
            val write = localWrites[binding] ?: binding
            return source.functions[write]?.let { FunctionValue(this, it) }
        }

        private fun TraceCursor.recordBinding(occurrence: CallOccurrence, binding: CallBindings) {
            invocationCalls[occurrence.site] = binding
            editorCalls.merge(occurrence.site, binding, CallBindings::merge)
        }

        private fun TraceCursor.resolveCallee(occurrence: CallOccurrence): CallTarget? {
            val call = occurrence.site
            val identifier = call.calledFunction ?: return null
            if (LuaIdentifierRoles.isMemberName(identifier)) return null
            val binding = bindingAtRead(identifier)
            if (binding != null) {
                // Even an unknown or non-callable value hides the builtin.
                recordBinding(occurrence, CallBindings.LUA)
                return functionValue(binding)
            }
            if (!call.isXMakeCallCandidate()) return null
            return Builtin(identifier.name)
        }

        private fun TraceCursor.executeCall(call: LuaFunctionCall) {
            val occurrence = CallOccurrence(invocation, call)
            // Capture the callee before argument evaluation can replace it.
            val target = resolveCallee(occurrence)
            if (target is Builtin) {
                builtinCallsInPreorder += occurrence
                if (opensDescriptionScope(call, target.name)) return executeScopeEntry(occurrence)
                recordBinding(occurrence, CallBindings.BUILTIN)
            }

            walkChildren(call, this)
            when (target) {
                is FunctionValue -> invoke(target, occurrence)
                is Builtin -> when (target.name) {
                    in IncludeCall.names -> executeInclude(occurrence)
                    "add_moduledirs", "add_toolchaindirs" ->
                        moduleDirectoryAdditions += ModuleDirectoryAddition(workingFile, call)
                }
                null -> Unit
            }
        }

        private fun TraceCursor.executeInclude(occurrence: CallOccurrence) {
            val call = occurrence.site
            includeOrigins.getOrPut(call) { linkedSetOf() } += workingFile
            val paths = IncludePathResolver.resolveBuiltin(call, workingFile) ?: return
            val entry = InvocationEntry.IncludedFile(occurrence)
            for (path in paths) {
                for (file in path.files) loadFile(file, entry)
            }
            // All writes from the included files become visible together in the caller.
            publishWrites(call, globalWrites.size)
        }

        private fun opensDescriptionScope(call: LuaFunctionCall, name: String): Boolean =
            when (val entry = DescriptionScopeCallClassifier.classify(name, scopeKinds)) {
                DescriptionScopeCall.NamespaceEntry -> true
                is DescriptionScopeCall.ConfigurationEntry ->
                    ConfigurationEntryCallParser.parse(entry, name, call).opensScope
                else -> false
            }

        /** All arguments are evaluated, but only argument two can run as a description callback. */
        private fun TraceCursor.executeScopeEntry(occurrence: CallOccurrence) {
            val call = occurrence.site
            // This path visits arguments individually instead of walking the complete call.
            call.calledFunction?.let(::recordRead)
            val arguments = call.arguments
            arguments.firstOrNull()?.let { walk(it, this) }
            val argument = arguments.getOrNull(1)

            // Capture a named callback now, before later arguments can rebind it.
            val inlineBody = argument?.directFunctionBody()
            val name = argument?.unparenthesized()?.let(::callbackName)
            val binding = name?.let(::bindingAtRead)
            val callback = binding?.let(::functionValue)
            val outcome = when {
                callback != null -> CallBindings.withCallback(name)
                name != null -> namedBody(call, binding)
                else -> CallBindings.BUILTIN
            }
            recordBinding(occurrence, outcome)
            for (index in 1 until arguments.size) walk(arguments[index], this)

            when {
                inlineBody != null -> {
                    insideCallback(inlineBody, globalWrites.size) {
                        traceBody(inlineBody) { this }
                    }
                    publishWrites(call, globalWrites.size)
                }
                callback != null -> invoke(callback, occurrence)
            }
        }

        private fun namedBody(call: LuaFunctionCall, binding: LuaIdentifier?): CallBindings {
            if (binding == null) return CallBindings.UNCERTAIN
            val write = localWrites[binding] ?: binding
            val value = LuaWrites.forFile(write.containingFile)[write]?.value ?: return CallBindings.UNCERTAIN
            val table = LuaStaticTableConstructors.table(value.unparenthesized()) ?: return CallBindings.UNCERTAIN
            if (call.calleeName == DescriptionScopeCallClassifier.NAMESPACE_ENTRY_NAME) return CallBindings.PERSISTENT
            return when (ConfigurationEntryCallParser.tableBodyShape(table)) {
                BodyShape.TABLE -> CallBindings.DICTIONARY
                BodyShape.ARRAY -> CallBindings.PERSISTENT
                else -> CallBindings.UNCERTAIN
            }
        }

        private fun callbackName(argument: PsiElement): LuaIdentifier? {
            val name = LuaPsiVisibleLeaves.firstWithin(argument) as? LuaIdentifier ?: return null
            return name.takeIf { LuaPsiVisibleLeaves.isOnlyWithin(argument, it) }
        }

        private fun TraceCursor.invoke(function: FunctionValue, caller: CallOccurrence) {
            val owner = function.owner
            owner.callers.getOrPut(function.body) { mutableSetOf() } += caller.site
            owner.traceBody(function.body) { block ->
                enterFunction(caller, owner.load, block)
            }
        }

        private inline fun traceBody(body: LuaFunctionBody, cursorFor: (LuaBlock) -> TraceCursor) {
            if (!activeFunctions.add(body)) return
            try {
                val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
                // Each invocation starts with fresh locals. Writes to captured outer bindings persist.
                localWrites.keys.removeIf { PsiTreeUtil.isAncestor(body, it, true) }
                walkChildren(block, cursorFor(block))
            } finally {
                activeFunctions.remove(body)
            }
        }
    }
}
