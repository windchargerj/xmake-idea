package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLocalAssignments
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.argumentCall
import io.xmake.lang.lua.psi.shape.definition
import io.xmake.lang.xmake.analysis.calls.ConfigurationEntryCallParser
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope

/**
 * A helper called under both `target` and `option` can run in either scope, even if it was
 * defined in another file. Use the callers' scopes for its body and for branches and
 * entry arguments that still depend on the caller.
 */
internal class FunctionScopePropagation(private val structure: ScopeRegions) {
    private val fileLength = structure.file.textLength

    private val callingScopes by lazy(LazyThreadSafetyMode.PUBLICATION) { resolveCallingScopes() }

    fun resolveRegions(): List<DomainRegion> {
        if (structure.callerDependent.isEmpty()) return structure.regions
        return structure.regions.map { region ->
            val flow = structure.callerDependent[region] ?: return@map region
            val view = flow.resolve(region.lookupView)
            if (view is ApiLookupView.UnknownCallers) {
                region.copy(lookupView = view, evidenceSource = DomainEvidenceSource.UNKNOWN)
            } else {
                region.copy(lookupView = view)
            }
        }
    }

    fun resolvedEntryInputs(): Map<LuaStatement, ApiLookupView> =
        structure.entryInputs.mapValues { (_, input) -> input.resolve(input.lookupView) }

    private fun DescriptionScopeFlow.resolve(definition: ApiLookupView): ApiLookupView {
        val body = inheritedFrom ?: return definition
        val callers = callingScopes[body] ?: return ApiLookupView.UnknownCallers(definition.primary)
        val scopes = callers.flatMapTo(mutableSetOf()) { scopesFor(it) }
        return ApiLookupView.Callers(scopes.sortedWith(scopeOrder))
    }

    /** Classify each reference once, before propagating scopes through recursive calls. */
    private sealed interface Caller {
        data class InScopes(val scopes: List<ExecutionScope>) : Caller
        data class InFunction(val body: LuaFunctionBody, val flow: DescriptionScopeFlow) : Caller
        data object Unknown : Caller
    }

    private fun inFile(source: PsiFile): FunctionScopePropagation =
        if (source === structure.file) this else source.scopeRegions().propagation

    // Shared by all files that reach one of these functions. Looking up a site only reads
    // the other file's structural ranges, never its callers.
    private val callersByBody: Map<LuaFunctionBody, Set<Caller>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val byWrite = mutableMapOf<LuaIdentifier, LuaFunctionBody>()
        val sites = structure.functions.associateWith { body ->
            ProgressManager.checkCanceled()
            val calls = structure.bindings.callers[body].orEmpty()
            val sources = calls.mapTo(mutableSetOf()) { call ->
                inFile(call.containingFile).callerAt(call)
            }
            val write = body.definition()?.bareName
            if (write != null) byWrite[write] = body
            else if (sources.isEmpty()) sources += body.anonymousCaller()
            sources
        }

        // Deferred hooks and uncertain branches have no execution edge. Resolve each remaining
        // use once, distinguishing the lexical declaration from the write that supplied its value.
        if (byWrite.isNotEmpty()) {
            val names = byWrite.keys.mapTo(mutableSetOf()) { it.name }
            PsiTreeUtil.processElements(structure.file) { element ->
                if (element is LuaIdentifier && element.name in names) {
                    ProgressManager.checkCanceled()
                    val body = element.untracedSource()?.let(byWrite::get)
                    if (body != null) sites.getValue(body) += element.caller()
                }
                true
            }
        }
        sites
    }

    private fun LuaIdentifier.untracedSource(): LuaIdentifier? {
        if (LuaIdentifierRoles.isBindingName(this) || LuaIdentifierRoles.isNameWrite(this)) return null
        val call = PsiTreeUtil.getParentOfType(this, LuaFunctionCall::class.java)
        if (call != null) {
            val observed = structure.bindings.calls[call]
            if (observed != null && (call.calledFunction === this || observed.namedCallback === this)) return null
        }
        val declaration = LuaNameVisibility.resolveBinding(this) ?: return null
        return LuaLocalAssignments.valueSource(declaration, this, textOffset)
    }

    private fun LuaFunctionBody.anonymousCaller(): Caller {
        val call = argumentCall() ?: return Caller.Unknown
        val index = call.arguments.indexOfFirst {
            PsiTreeUtil.isAncestor(it, this, false)
        }
        return argumentCaller(call, index)
    }

    private fun LuaIdentifier.caller(): Caller {
        val call = PsiTreeUtil.getParentOfType(this, LuaFunctionCall::class.java, false) ?: return Caller.Unknown
        if (call.calledFunction === this) return callerAt(call)
        val index = call.arguments.indexOfFirst {
            LuaPsiVisibleLeaves.isOnlyWithin(it, this)
        }
        return argumentCaller(call, index)
    }

    private fun argumentCaller(call: LuaFunctionCall, index: Int): Caller {
        if (index < 0) return Caller.Unknown
        // Passing a function to an arbitrary Lua replacement proves no execution environment.
        if (!structure.bindings.isUnshadowedCandidate(call)) return Caller.Unknown
        val view = innermostRegionAt(call.textRange.startOffset)?.lookupView ?: return Caller.Unknown
        if (view.allScopes { it.isScript }) return callerAt(call)
        val roots = view.possibleScopes.map { it.root }.distinct()
        if (index == 1) {
            val entry = call.calleeName?.let { ConfigurationEntryCallParser.parse(it, call, structure.scopeKinds) }
            if (entry != null && entry.opensScope) {
                return Caller.InScopes(roots.map { ExecutionScope.Configuration(setOf(entry.scopeKind), it) })
            }
        }
        if (call.registersScript()) return Caller.InScopes(roots.map { ExecutionScope.Script(it) })
        return callerAt(call)
    }

    private fun callerAt(call: LuaFunctionCall): Caller {
        val flow = structure.entryInputs.forArgument(call) ?: run {
            val region = innermostRegionAt(call.textRange.startOffset) ?: return Caller.Unknown
            structure.callerDependent[region] ?: return Caller.InScopes(region.lookupView.possibleScopes)
        }
        val body = flow.inheritedFrom ?: return Caller.InScopes(flow.lookupView.possibleScopes)
        return Caller.InFunction(body, flow)
    }

    private fun innermostRegionAt(offset: Int): DomainRegion? =
        DomainRegionSelection.innermostAt(structure.regions, offset, fileLength)

    private data class Call(val callee: LuaFunctionBody, val flow: DescriptionScopeFlow)

    /** Follow callers across files using only structural regions. Each new (function, scope)
     *  reaches its callees once, even if the call graph contains a cycle. */
    private fun resolveCallingScopes(): Map<LuaFunctionBody, Set<ExecutionScope>> {
        val scopes = mutableMapOf<LuaFunctionBody, MutableSet<ExecutionScope>>()
        val calls = mutableMapOf<LuaFunctionBody, MutableList<Call>>()
        val pending = ArrayDeque<Pair<LuaFunctionBody, ExecutionScope>>()
        val unknown = ArrayDeque<LuaFunctionBody>()

        fun record(body: LuaFunctionBody, scope: ExecutionScope) {
            if (scopes.getValue(body).add(scope)) pending.addLast(body to scope)
        }

        // Discover the graph backwards from this file. Direct calls seed the forward pass.
        val functions = ArrayDeque(structure.functions)
        while (functions.isNotEmpty()) {
            ProgressManager.checkCanceled()
            val body = functions.removeFirst()
            if (body in scopes) continue
            scopes[body] = mutableSetOf()
            for (caller in inFile(body.containingFile).callersByBody[body].orEmpty()) {
                when (caller) {
                    is Caller.InScopes -> for (scope in caller.scopes) record(body, scope)
                    is Caller.InFunction -> {
                        calls.getOrPut(caller.body) { mutableListOf() } += Call(body, caller.flow)
                        functions += caller.body
                    }
                    Caller.Unknown -> unknown += body
                }
            }
        }

        while (pending.isNotEmpty()) {
            ProgressManager.checkCanceled()
            val (body, scope) = pending.removeFirst()
            for (call in calls[body].orEmpty()) {
                for (next in call.flow.scopesFor(scope)) record(call.callee, next)
            }
        }

        // Only now is an empty set conclusive (e.g. recursion without an outside caller).
        // One unknown caller invalidates a callee even if another caller supplied a scope.
        for ((body, known) in scopes) if (known.isEmpty()) unknown += body
        while (unknown.isNotEmpty()) {
            ProgressManager.checkCanceled()
            val body = unknown.removeFirst()
            if (scopes.remove(body) == null) continue
            for (call in calls[body].orEmpty()) unknown += call.callee
        }
        return scopes
    }
}
