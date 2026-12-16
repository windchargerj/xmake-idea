package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.argumentCall
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.language.source.FileIdentity

// An empty set is pending during propagation. Null means a caller cannot be determined.
private typealias CallingScopes = Map<LuaFunctionBody, Set<ExecutionScope>?>

internal class LocalFunctionCallingScopes(
    private val functions: List<LuaFunctionBody>,
    private val structuralRegions: List<DomainRegion>,
    private val callerDependent: Map<DomainRegion, DescriptionScopeFlow>,
    private val fileIdentity: FileIdentity,
    private val scopeKinds: Collection<String>,
    private val fileLength: Int,
) {
    /** Classify each reference once, before propagating scopes through recursive calls. */
    private sealed interface Caller {
        data class InScopes(val scopes: List<ExecutionScope>) : Caller
        data class InFunction(val body: LuaFunctionBody, val branches: DescriptionScopeFlow? = null) : Caller
        data object Unknown : Caller
    }

    fun resolveRegions(): List<DomainRegion> {
        if (functions.isEmpty()) return structuralRegions
        val identifiersByName = PsiTreeUtil.findChildrenOfType(
            functions.first().containingFile, LuaIdentifier::class.java
        ).groupBy { it.name }
        val callers = functions.associateWith { body ->
            ProgressManager.checkCanceled()
            val declaration = body.declaredName()
            if (declaration == null) {
                listOf(body.anonymousCaller())
            } else {
                identifiersByName[declaration.name].orEmpty()
                    .filter { it !== declaration && LuaNameVisibility.resolveBinding(it) === declaration }
                    .map { it.caller() }
            }
        }
        val scopes = resolveCallingScopes(callers)
        return buildList {
            for (region in structuralRegions) {
                val branches = callerDependent[region]
                add(if (branches == null) region else resolveBranches(region, branches, scopes))
            }
            functions.mapTo(this) { function -> functionRegion(function, scopes.getValue(function)) }
        }
    }

    private fun resolveBranches(
        region: DomainRegion,
        branches: DescriptionScopeFlow,
        scopes: CallingScopes,
    ): DomainRegion {
        val offset = requireNotNull(region.rangeStartOffset)
        val owner = functions.lastOrNull { it.textRange.contains(offset) }
        val inherited = owner?.let { scopes.getValue(it) } ?: return region.copy(
            lookupView = ApiLookupView.UnknownCallers(region.lookupView.primary),
            evidenceSource = DomainEvidenceSource.UNKNOWN,
        )
        return region.copy(lookupView = branches.lookupFromCallers(inherited))
    }

    private fun LuaFunctionBody.declaredName(): LuaIdentifier? {
        val statement = PsiTreeUtil.getParentOfType(this, LuaStatement::class.java, false) ?: return null
        statement.children.filterIsInstance<LuaIdentifier>().singleOrNull()?.let { return it }
        PsiTreeUtil.findChildOfType(statement, LuaFunctionName::class.java)?.let { functionName ->
            return PsiTreeUtil.findChildrenOfType(functionName, LuaIdentifier::class.java).singleOrNull()
        }

        val value = PsiTreeUtil.findChildOfType(statement, LuaExpressionList::class.java)?.getExpressions()?.singleOrNull()
            ?: return null
        val names = PsiTreeUtil.findChildOfType(statement, LuaAttributeNameList::class.java)
            ?.let { PsiTreeUtil.findChildrenOfType(it, LuaIdentifier::class.java) } ?: return null
        return if (names.size == 1 && value.textRange == this.parent.textRange) names.single() else null
    }

    private fun LuaFunctionBody.anonymousCaller(): Caller {
        val call = argumentCall() ?: return Caller.Unknown
        val index = call.arguments.indexOfFirst {
            PsiTreeUtil.findChildOfType(it, LuaFunctionBody::class.java) == this
        }
        return argumentCaller(call, index)
    }

    private fun LuaIdentifier.caller(): Caller {
        val call = PsiTreeUtil.getParentOfType(this, LuaFunctionCall::class.java, false) ?: return Caller.Unknown
        if (call.calledFunction === this) return callerAt(call.textRange.startOffset)
        val index = call.arguments.indexOfFirst {
            PsiTreeUtil.findChildrenOfType(it, LuaIdentifier::class.java).singleOrNull() === this
        }
        return argumentCaller(call, index)
    }

    private fun argumentCaller(call: LuaFunctionCall, index: Int): Caller {
        if (index < 0) return Caller.Unknown
        val offset = call.textRange.startOffset
        if (!call.isXMakeCallCandidate()) return callerAt(offset)
        val entry = call.calleeName?.let { ConfigurationEntryCallParser.parse(it, call, scopeKinds) }
        val scopes = innermostRegionAt(offset)?.lookupView?.possibleScopes ?: return Caller.Unknown
        if (scopes.all { it.isScript }) return callerAt(offset)
        val roots = scopes.map { it.root }.distinct()
        return when {
            entry != null && entry.opensScope && index == 1 ->
                Caller.InScopes(roots.map { ExecutionScope.Configuration(setOf(entry.scopeKind), it) })
            call.registersScript() -> Caller.InScopes(roots.map { ExecutionScope.Script(it) })
            else -> callerAt(offset)
        }
    }

    private fun callerAt(offset: Int): Caller {
        val enclosing = functions.lastOrNull { it.textRange.contains(offset) }
        val region = innermostRegionAt(offset) ?: return Caller.Unknown
        val start = region.rangeStartOffset
        if (enclosing != null) {
            if (start == null || start <= enclosing.textRange.startOffset) return Caller.InFunction(enclosing)
            // A conditional entry overrides the caller's scope only on paths that execute it.
            callerDependent[region]?.let { return Caller.InFunction(enclosing, it) }
        }
        return Caller.InScopes(region.lookupView.possibleScopes)
    }

    private fun innermostRegionAt(offset: Int): DomainRegion? =
        DomainRegionSelection.innermostAt(structuralRegions, offset, fileLength)

    private fun resolveCallingScopes(callers: Map<LuaFunctionBody, List<Caller>>): CallingScopes {
        var scopes: CallingScopes = functions.associateWith { emptySet() }
        while (true) {
            ProgressManager.checkCanceled()
            val next = callers.mapValues { (function, sources) ->
                if (scopes.getValue(function) == null) null else collectScopes(sources, scopes)
            }
            if (next != scopes) {
                scopes = next
                continue
            }

            // Once recursion settles, propagate unknown callers from unreachable functions.
            val unreached = functions.filter { scopes.getValue(it)?.isEmpty() == true }
            if (unreached.isEmpty()) return scopes
            scopes = scopes + unreached.associateWith { null }
        }
    }

    private fun collectScopes(callers: List<Caller>, scopes: CallingScopes): Set<ExecutionScope>? {
        val result = linkedSetOf<ExecutionScope>()
        for (caller in callers) {
            when (caller) {
                is Caller.InScopes -> result += caller.scopes
                is Caller.InFunction -> {
                    val inherited = scopes.getValue(caller.body) ?: return null
                    if (inherited.isEmpty()) continue
                    result += caller.branches?.lookupFromCallers(inherited)?.possibleScopes ?: inherited
                }
                Caller.Unknown -> return null
            }
        }
        return result
    }

    private fun functionRegion(function: LuaFunctionBody, callingScopes: Set<ExecutionScope>?): DomainRegion {
        val range = function.textRange
        val view = if (callingScopes == null) {
            val definition = innermostRegionAt(range.startOffset) ?: structuralRegions.first()
            ApiLookupView.UnknownCallers(definition.lookupView.primary)
        } else {
            ApiLookupView.Callers(callingScopes.sortedWith(scopeOrder))
        }
        val evidence = if (callingScopes == null) DomainEvidenceSource.UNKNOWN else DomainEvidenceSource.PARSED
        return DomainRegion(
            location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset),
            lookupView = view,
            evidenceSource = evidence,
        )
    }
}
