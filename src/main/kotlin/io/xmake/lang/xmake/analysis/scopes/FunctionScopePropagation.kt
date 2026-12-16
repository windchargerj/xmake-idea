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

    fun resolveRegions(): List<DomainRegion> {
        if (structure.functions.isEmpty()) return structure.regions
        return buildList {
            for (region in structure.regions) {
                val branches = structure.callerDependent[region]
                add(if (branches == null) region else resolveBranches(region, branches))
            }
            structure.functions.mapTo(this) { function -> functionRegion(function, knownScopes(function)) }
        }
    }

    fun argumentViews(): Map<LuaStatement, ApiLookupView> = structure.entryInputs.mapValues { (statement, input) ->
        input.viewAt(statement.textOffset)
    }

    private fun resolveBranches(region: DomainRegion, branches: DescriptionScopeFlow): DomainRegion {
        val view = branches.viewAt(requireNotNull(region.rangeStartOffset))
        val evidence = if (view is ApiLookupView.UnknownCallers) DomainEvidenceSource.UNKNOWN else region.evidenceSource
        return region.copy(lookupView = view, evidenceSource = evidence)
    }

    private fun functionRegion(function: LuaFunctionBody, callingScopes: Set<ExecutionScope>?): DomainRegion {
        val range = function.textRange
        val view = if (callingScopes == null) {
            val definition = innermostRegionAt(range.startOffset) ?: structure.regions.first()
            ApiLookupView.UnknownCallers(definition.lookupView.primary)
        } else {
            ApiLookupView.Callers(callingScopes.sortedWith(scopeOrder))
        }
        val evidence = if (callingScopes == null) DomainEvidenceSource.UNKNOWN else DomainEvidenceSource.PARSED
        return DomainRegion(
            location = structure.fileIdentity.toSemanticLocation(range.startOffset, range.endOffset),
            lookupView = view,
            evidenceSource = evidence,
        )
    }

    private fun DescriptionScopeFlow.viewAt(offset: Int): ApiLookupView {
        if (!inheritsCaller) return lookupView()
        val inherited = enclosingFunction(offset)?.let(::knownScopes)
            ?: return ApiLookupView.UnknownCallers(lookupView().primary)
        return lookupFromCallers(inherited)
    }

    private fun knownScopes(body: LuaFunctionBody): Set<ExecutionScope>? =
        when (val result = resolved.getValue(body)) {
            is CallingScopes.Known -> result.scopes
            CallingScopes.Unknown -> null
            CallingScopes.Pending -> error("Unresolved caller after propagation")
        }

    private val resolved by lazy(LazyThreadSafetyMode.PUBLICATION) {
        resolveCallingScopes(reachableCallers())
    }

    /** Classify each reference once, before propagating scopes through recursive calls. */
    private sealed interface Caller {
        data class InScopes(val scopes: List<ExecutionScope>) : Caller
        data class InFunction(val body: LuaFunctionBody, val branches: DescriptionScopeFlow? = null) : Caller
        data object Unknown : Caller
    }

    // Cross-file recursion belongs to the same fixed point. Read structural regions only.
    private fun reachableCallers(): Map<LuaFunctionBody, List<Caller>> {
        val callers = mutableMapOf<LuaFunctionBody, List<Caller>>()
        val pending = ArrayDeque(structure.functions)
        while (pending.isNotEmpty()) {
            ProgressManager.checkCanceled()
            val body = pending.removeFirst()
            if (body in callers) continue
            val sites = inFile(body.containingFile).callersByBody[body] ?: listOf(Caller.Unknown)
            callers[body] = sites
            for (site in sites) if (site is Caller.InFunction) pending += site.body
        }
        return callers
    }

    private fun inFile(source: PsiFile): FunctionScopePropagation =
        if (source === structure.file) this else source.scopeRegions().propagation

    // Shared by all files that reach one of these functions. Looking up a site only reads
    // the other file's structural ranges, never its callers.
    private val callersByBody by lazy(LazyThreadSafetyMode.PUBLICATION) {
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
        sites.mapValues { it.value.toList() }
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
        val offset = call.textRange.startOffset
        // Passing a function to an arbitrary Lua replacement proves no execution environment.
        if (!structure.bindings.isUnshadowedCandidate(call)) return Caller.Unknown
        val entry = call.calleeName?.let { ConfigurationEntryCallParser.parse(it, call, structure.scopeKinds) }
        val scopes = innermostRegionAt(offset)?.lookupView?.possibleScopes ?: return Caller.Unknown
        if (scopes.all { it.isScript }) return callerAt(call)
        val roots = scopes.map { it.root }.distinct()
        return when {
            entry != null && entry.opensScope && index == 1 ->
                Caller.InScopes(roots.map { ExecutionScope.Configuration(setOf(entry.scopeKind), it) })
            call.registersScript() -> Caller.InScopes(roots.map { ExecutionScope.Script(it) })
            else -> callerAt(call)
        }
    }

    private fun callerAt(call: LuaFunctionCall): Caller {
        val offset = call.textRange.startOffset
        val enclosing = enclosingFunction(offset)
        structure.entryInputs.forArgument(call)?.let { input ->
            if (input.inheritsCaller && enclosing != null) return Caller.InFunction(enclosing, input)
            return Caller.InScopes(input.lookupView().possibleScopes)
        }
        val region = innermostRegionAt(offset) ?: return Caller.Unknown
        val start = region.rangeStartOffset
        if (enclosing != null) {
            if (start == null || start <= enclosing.textRange.startOffset) return Caller.InFunction(enclosing)
            // A conditional entry overrides the caller's scope only on paths that execute it.
            structure.callerDependent[region]?.let { return Caller.InFunction(enclosing, it) }
        }
        return Caller.InScopes(region.lookupView.possibleScopes)
    }

    private fun enclosingFunction(offset: Int): LuaFunctionBody? =
        structure.functions.lastOrNull { it.textRange.contains(offset) }

    private fun innermostRegionAt(offset: Int): DomainRegion? =
        DomainRegionSelection.innermostAt(structure.regions, offset, fileLength)

    // A recursive edge can be pending while other callers still contribute evidence.
    // An unknown caller, once found, prevents a definite result.
    private sealed interface CallingScopes {
        data object Pending : CallingScopes
        data object Unknown : CallingScopes
        data class Known(val scopes: Set<ExecutionScope>) : CallingScopes
    }

    private fun resolveCallingScopes(callers: Map<LuaFunctionBody, List<Caller>>): Map<LuaFunctionBody, CallingScopes> {
        val scopes = mutableMapOf<LuaFunctionBody, CallingScopes>()
        val dependents = mutableMapOf<LuaFunctionBody, MutableSet<LuaFunctionBody>>()
        for ((function, sites) in callers) {
            scopes[function] = CallingScopes.Pending
            for (site in sites) if (site is Caller.InFunction) {
                dependents.getOrPut(site.body) { mutableSetOf() } += function
            }
        }

        // Only a change at a caller can change its callees. Coalesce pending updates
        // when several paths enter the same recursive component.
        val pending = ArrayDeque(callers.keys)
        val queued = callers.keys.toMutableSet()
        fun scheduleDependents(function: LuaFunctionBody) {
            for (dependent in dependents[function].orEmpty()) {
                if (queued.add(dependent)) pending += dependent
            }
        }
        fun propagate() {
            while (pending.isNotEmpty()) {
                ProgressManager.checkCanceled()
                val function = pending.removeFirst()
                queued.remove(function)
                val previous = scopes.getValue(function)
                if (previous == CallingScopes.Unknown) continue
                val next = collectScopes(callers.getValue(function), scopes)
                if (previous == next) continue
                scopes[function] = next
                scheduleDependents(function)
            }
        }

        propagate()
        // Recursion with no reachable caller is unknown, even if a callee also has a known caller.
        for (function in callers.keys) {
            if (scopes[function] != CallingScopes.Pending) continue
            scopes[function] = CallingScopes.Unknown
            scheduleDependents(function)
        }
        propagate()
        return scopes
    }

    private fun collectScopes(
        callers: List<Caller>,
        scopes: Map<LuaFunctionBody, CallingScopes>,
    ): CallingScopes {
        val result = linkedSetOf<ExecutionScope>()
        for (caller in callers) {
            when (caller) {
                is Caller.InScopes -> result += caller.scopes
                is Caller.InFunction -> when (val inherited = scopes.getValue(caller.body)) {
                    CallingScopes.Unknown -> return CallingScopes.Unknown
                    CallingScopes.Pending -> continue
                    is CallingScopes.Known -> {
                        val view = caller.branches?.lookupFromCallers(inherited.scopes)
                        result += view?.possibleScopes ?: inherited.scopes
                    }
                }
                Caller.Unknown -> return CallingScopes.Unknown
            }
        }
        return if (result.isEmpty()) CallingScopes.Pending else CallingScopes.Known(result)
    }
}
