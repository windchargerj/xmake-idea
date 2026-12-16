package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaReturnStatement
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.lua.psi.shape.LuaLiteralKind
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.lua.psi.shape.directFunctionBody
import io.xmake.lang.lua.psi.shape.literalKind
import io.xmake.lang.lua.psi.shape.unparenthesized
import io.xmake.lang.xmake.analysis.calls.CallBindings
import io.xmake.lang.xmake.analysis.calls.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.description.project.DescriptionEnvironment.Binding
import io.xmake.lang.xmake.analysis.description.project.DescriptionEnvironment.Locals
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall.BodyShape

internal class DescriptionTracer(private val placeFile: PsiFile) {
    private val scopeKinds = projectScopeKinds(placeFile)
    private val sources = linkedMapOf<VirtualFile, DescriptionSource>()
    private val loads = mutableListOf<FileLoad>()
    private val activeFiles = mutableSetOf<VirtualFile>()
    private val activeFunctions = mutableSetOf<LuaFunctionBody>()
    private val environment = DescriptionEnvironment()
    private val writeCount get() = environment.globalWrites.size
    private val moduleDirectoryAdditions = mutableListOf<ModuleDirectoryAddition>()
    private val includeOrigins = mutableMapOf<LuaFunctionCall, MutableSet<VirtualFile>>()

    fun build(rootSource: VirtualFile): DescriptionModel {
        loadFile(rootSource, InvocationEntry.RootFile)
        return DescriptionModel(
            files = sources.values.toList(),
            loads = loads.toList(),
            globalWrites = environment.globalWrites.toList(),
            writeCountAtRead = environment.writeCountAtRead,
            moduleDirectoryAdditions = moduleDirectoryAdditions.toList(),
            includeOrigins = includeOrigins,
        )
    }

    private fun loadFile(file: VirtualFile, entry: InvocationEntry.File) {
        ProgressManager.checkCanceled()
        if (!file.isValid) return
        val source = sources.getOrPut(file) { DescriptionSource.read(file, placeFile) ?: return }
        val load = FileLoad(source, entry, skippedByCycle = !activeFiles.add(file), writesAtEntry = writeCount)
        loads += load
        if (load.skippedByCycle) return
        try {
            val block = PsiTreeUtil.findChildOfType(source.psi, LuaBlock::class.java) ?: return
            Execution(BlockInvocation(load, block, entry), Locals(load)).walkFrom(block.firstChild)
        } finally {
            activeFiles.remove(file)
        }
    }

    private inner class Execution(
        private val invocation: BlockInvocation,
        private val locals: Locals,
        private val callbackEnd: Int? = null,
    ) {
        // A named function runs in its caller's directory. Only the caller records
        // its effects at a file offset, once the function returns.
        private val workingFile = invocation.workingFile
        private val fileLoad = invocation.definingLoad.takeIf { invocation.entry is InvocationEntry.File }
        private var returned = false

        fun walkFrom(first: PsiElement?) {
            // The PSI children array omits identifier leaves.
            var child = first
            while (child != null && !returned) {
                walk(child)
                child = child.nextSibling
            }
        }

        private fun walk(element: PsiElement) {
            when (element) {
                is LuaStatement -> executeStatement(element)
                is LuaReturnStatement -> {
                    walkFrom(element.firstChild)
                    returned = true
                }
                is LuaExpression -> evaluateExpression(element)
                is LuaFunctionCall -> executeCall(element)
                is LuaIdentifier -> environment.recordRead(element)
                is LuaFunctionBody -> Unit // A function literal creates a value without running its body.
                else -> walkFrom(element.firstChild)
            }
        }

        /** Like an if condition, the left operand always runs. The right may be skipped. */
        private fun evaluateExpression(expression: LuaExpression) {
            val left = expression.firstChild as? LuaExpression ?: return walkFrom(expression.firstChild)
            val operator = PsiTreeUtil.skipWhitespacesAndCommentsForward(left) ?: return walkFrom(left)
            val needsTruthyLeft = when (operator.text) {
                "and" -> true
                "or" -> false
                else -> return walkFrom(left)
            }
            walk(left)
            val truthy = when (left.literalKind()) {
                LuaLiteralKind.NIL -> false
                LuaLiteralKind.BOOLEAN -> left.unparenthesized().textMatches("true")
                LuaLiteralKind.EXPRESSION, LuaLiteralKind.INCOMPLETE -> return
                else -> true // Lua treats even zero and empty strings as true.
            }
            if (truthy == needsTruthyLeft) walkFrom(operator.nextSibling)
        }

        private fun executeStatement(statement: LuaStatement) {
            ProgressManager.checkCanceled()
            when (val flow = LuaLiteralBranches.of(statement)) {
                LuaLiteralBranches.Unconditional -> {
                    walkFrom(statement.firstChild)
                    val before = writeCount
                    environment.assign(statement, locals)
                    if (writeCount != before) publishAfter(statement)
                }
                is LuaLiteralBranches.If -> {
                    for (condition in flow.conditionsEvaluatedOnEveryLoad) walk(condition)
                    walkFrom(flow.blockThatAlwaysRuns?.firstChild)
                }
                LuaLiteralBranches.Uncertain -> Unit
            }
        }

        private fun executeCall(call: LuaFunctionCall) {
            val args = call.firstArgumentList ?: return walkFrom(call.firstChild)
            val callee = args.calledFunction
            if (callee == null || LuaIdentifierRoles.isMemberName(callee)) return walkFrom(call.firstChild)

            // Capture the callee before any argument can replace it.
            val binding = environment.resolve(callee, locals)
            val occurrence = CallOccurrence(invocation, call)
            if (binding == null) {
                if (!call.isXMakeCallCandidate()) return walkFrom(call.firstChild)
                invocation.definingLoad.recordBuiltin(occurrence)
            }
            environment.recordRead(callee)

            val before = writeCount
            when {
                binding != null -> {
                    // An unknown or non-callable Lua value still hides the builtin.
                    invocation.bind(call, CallBindings.lua(binding.declaration))
                    walkFrom(args.firstChild)
                    invoke(binding, occurrence)
                }
                opensDescriptionScope(call, callee.name) -> executeScopeEntry(occurrence, callee.name)
                else -> {
                    invocation.bind(call, CallBindings.BUILTIN)
                    walkFrom(args.firstChild)
                    when (callee.name) {
                        in IncludeCall.names -> executeInclude(occurrence)
                        "add_moduledirs", "add_toolchaindirs" ->
                            moduleDirectoryAdditions += ModuleDirectoryAddition(workingFile, call)
                    }
                }
            }
            if (writeCount != before) publishAfter(args)

            // Lua groups f()(g()) into one node. The first call returns before g() runs.
            walkFrom(args.nextSibling)
        }

        private fun executeInclude(occurrence: CallOccurrence) {
            val call = occurrence.site
            includeOrigins.getOrPut(call) { linkedSetOf() } += workingFile
            val paths = IncludePathResolver.resolveBuiltin(call, workingFile) ?: return
            val entry = InvocationEntry.IncludedFile(occurrence)
            for (path in paths) {
                for (file in path.files) loadFile(file, entry)
            }
        }

        private fun executeScopeEntry(occurrence: CallOccurrence, callee: String) {
            val call = occurrence.site
            val arguments = call.arguments
            arguments.firstOrNull()?.let(::walk)

            // Only the second argument supplies the body. Capture its value now, run it after all arguments.
            val argument = arguments.getOrNull(1)
            val inlineBody = argument?.directFunctionBody()
            val name = if (inlineBody == null) {
                argument?.unparenthesized()?.let(LuaDirectExpressionShapes::identifierExpression)
            } else null
            val binding = name?.let { environment.resolve(it, locals) }
            val outcome = when {
                name == null -> CallBindings.BUILTIN
                binding?.write?.body != null -> CallBindings.withCallback(name)
                else -> namedBody(callee, binding)
            }
            invocation.bind(call, outcome)
            for (index in 1 until arguments.size) walk(arguments[index])

            when {
                inlineBody != null -> executeInlineCallback(inlineBody)
                binding != null -> invoke(binding, occurrence)
            }
        }

        private fun invoke(binding: Binding, caller: CallOccurrence) {
            val body = binding.write?.body ?: return
            val load = binding.captured.load
            load.recordCaller(body, caller.site)
            // A function can reload its own definition while the original call is still active.
            if (!activeFunctions.add(body)) return
            try {
                val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
                val function = BlockInvocation(load, block, InvocationEntry.Function(caller))
                Execution(function, Locals(body, binding.captured)).walkFrom(block.firstChild)
            } finally {
                activeFunctions.remove(body)
            }
        }

        private fun executeInlineCallback(body: LuaFunctionBody) {
            val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
            // Later arguments have already run. Their effects are visible throughout the callback.
            val range = body.textRange
            fileLoad?.checkpoint(range.startOffset, range.endOffset, writeCount)
            Execution(invocation, Locals(body, locals), callbackEnd = range.endOffset).walkFrom(block.firstChild)
        }

        private fun publishAfter(element: PsiElement) {
            fileLoad?.checkpoint(element.textRange.endOffset, callbackEnd, writeCount)
        }
    }

    private fun opensDescriptionScope(call: LuaFunctionCall, name: String): Boolean =
        when (val entry = DescriptionScopeCallClassifier.classify(name, scopeKinds)) {
            DescriptionScopeCall.NamespaceEntry -> true
            is DescriptionScopeCall.ConfigurationEntry ->
                ConfigurationEntryCallParser.parse(entry, name, call).opensScope
            else -> false
        }

    private fun namedBody(callee: String, binding: Binding?): CallBindings {
        val value = binding?.write?.value ?: return CallBindings.UNKNOWN_NAMED_BODY
        val table = LuaStaticTableConstructors.table(value.unparenthesized()) ?: return CallBindings.UNKNOWN_NAMED_BODY
        if (callee == DescriptionScopeCallClassifier.NAMESPACE_ENTRY_NAME) return CallBindings.KEEPS_SCOPE
        return when (ConfigurationEntryCallParser.tableBodyShape(table)) {
            BodyShape.TABLE -> CallBindings.CLOSES_SCOPE
            BodyShape.ARRAY -> CallBindings.KEEPS_SCOPE
            else -> CallBindings.UNKNOWN_NAMED_BODY
        }
    }
}
