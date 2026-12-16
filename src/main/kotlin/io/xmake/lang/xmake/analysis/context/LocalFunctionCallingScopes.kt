package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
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
import io.xmake.lang.xmake.analysis.lookup.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull

internal class LocalFunction(val body: LuaFunctionBody)

/** How the value of a function reaches the place it runs. */
internal sealed interface Use {
    data class Called(val call: LuaFunctionCall) : Use
    data class Argument(val call: LuaFunctionCall, val index: Int) : Use
    data object Unfollowed : Use
}

// null means unknown callers. An empty set means no caller has reached the function yet.
private typealias CallingScopes = Map<LocalFunction, Set<DomainRegion>?>

internal object LocalFunctionCallingScopes {

    fun regionsToAdd(
        functions: List<LocalFunction>,
        walkedRegions: List<DomainRegion>,
        fileIdentity: String,
        scopeKinds: Collection<String>,
        fileLength: Int,
    ): List<DomainRegion> {
        if (functions.isEmpty()) return emptyList()
        return Scopes(functions, walkedRegions, fileIdentity, scopeKinds, fileLength).resolve()
    }

    private class Scopes(
        private val functions: List<LocalFunction>,
        private val walkedRegions: List<DomainRegion>,
        private val fileIdentity: String,
        private val scopeKinds: Collection<String>,
        private val fileLength: Int,
    ) {
        fun resolve(): List<DomainRegion> {
            val identifiers = PsiTreeUtil.findChildrenOfType(
                functions.first().body.containingFile,
                LuaIdentifier::class.java,
            ).toList()
            val usesByFunction = functions.associateWith { function -> function.body.uses(identifiers) }
            val callingScopes = resolveCallingScopes(usesByFunction)
            return functions.map { function -> functionRegion(function, callingScopes.getValue(function)) }
        }

        private fun LuaFunctionBody.uses(identifiers: List<LuaIdentifier>): List<Use> {
            val name = declaredName()
            if (name != null) {
                return identifiers.filter { identifier ->
                    identifier !== name &&
                        identifier.name == name.name &&
                        LuaNameVisibility.resolveBinding(identifier) === name
                }.map { it.use() }
            }

            val call = argumentCall() ?: return listOf(Use.Unfollowed)
            val index = call.arguments.indexOfFirst {
                PsiTreeUtil.findChildOfType(it, LuaFunctionBody::class.java) == this
            }
            return listOf(if (index < 0) Use.Unfollowed else Use.Argument(call, index))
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

        private fun LuaIdentifier.use(): Use {
            val call = PsiTreeUtil.getParentOfType(this, LuaFunctionCall::class.java, false) ?: return Use.Unfollowed
            if (call.calledFunction === this) return Use.Called(call)
            val index = call.arguments.indexOfFirst {
                PsiTreeUtil.findChildrenOfType(it, LuaIdentifier::class.java).singleOrNull() === this
            }
            return if (index < 0) Use.Unfollowed else Use.Argument(call, index)
        }

        private fun resolveCallingScopes(usesByFunction: Map<LocalFunction, List<Use>>): CallingScopes {
            var scopes: CallingScopes = functions.associateWith { emptySet() }
            while (true) {
                ProgressManager.checkCanceled()
                val next = functions.associateWith { function ->
                    if (scopes.getValue(function) == null) return@associateWith null
                    computeScopes(function, usesByFunction.getValue(function), scopes)
                }
                // Compare sets so mutually recursive calls can converge regardless of discovery order.
                if (next != scopes) {
                    scopes = next
                    continue
                }

                // Only now can we mark unreachable functions unknown and propagate that to their callees.
                ProgressManager.checkCanceled()
                val unreached = functions.filter { scopes[it]?.isEmpty() == true }
                if (unreached.isEmpty()) return scopes
                scopes = scopes + unreached.associateWith { null }
            }
        }

        private fun computeScopes(
            function: LocalFunction,
            uses: List<Use>,
            callingScopes: CallingScopes,
        ): Set<DomainRegion>? {
            val scopes = linkedSetOf<DomainRegion>()
            var unknown = false
            for (use in uses) {
                val atUse = when (use) {
                    Use.Unfollowed -> null
                    is Use.Called -> scopeAt(use.call, function, callingScopes)
                    is Use.Argument -> callbackScope(use)?.let { setOf(it) }
                        ?: scopeAt(use.call, function, callingScopes)
                }
                if (atUse == null) unknown = true else scopes += atUse
            }
            return if (unknown) null else scopes
        }

        private fun callbackScope(argument: Use.Argument): DomainRegion? {
            val call = argument.call
            if (!call.isXMakeCallCandidate()) return null
            val entry = call.calleeName?.let { ConfigurationEntryCallParser.parse(it, call, scopeKinds) }
            return when {
                entry != null && entry.opensScope && argument.index == 1 ->
                    callbackRegion(call, DomainKind.CONFIGURATION, entry.scopeKind)
                call.registersScript() -> callbackRegion(call, DomainKind.SCRIPT)
                else -> null
            }
        }

        private fun callbackRegion(
            call: LuaFunctionCall,
            domain: DomainKind,
            scopeKind: ConfigurationDomainType? = null,
        ): DomainRegion {
            val offset = call.textRange.startOffset
            val root = innermostRegionAt(offset)?.root ?: DomainRoot.Global
            val kind = if (domain == DomainKind.SCRIPT) "script" else scopeKind?.toDescriptionKeywordOrNull() ?: "unknown"
            return DomainRegion(
                id = stableRegionId(fileIdentity, "function", kind, root.stableIdPart()),
                location = fileIdentity.toSemanticLocation(offset, offset),
                domain = domain,
                configurationType = scopeKind,
                root = root,
                evidenceSource = DomainEvidenceSource.PARSED
            )
        }

        private fun scopeAt(
            place: PsiElement,
            function: LocalFunction,
            callingScopes: CallingScopes,
        ): Set<DomainRegion>? {
            val offset = place.textRange.startOffset
            val enclosing = functions.lastOrNull { it.body.textRange.contains(offset) }
            val region = innermostRegionAt(offset)
            val regionStart = region?.rangeStartOffset
            if (enclosing == null || (regionStart != null && regionStart > enclosing.body.textRange.startOffset)) {
                return region?.let { setOf(it) }
            }
            return if (enclosing === function) emptySet() else callingScopes[enclosing]
        }

        private fun innermostRegionAt(offset: Int): DomainRegion? =
            DomainRegionSelection.regionsAt(walkedRegions, offset, fileLength).firstOrNull()

        private fun functionRegion(function: LocalFunction, callingScopes: Set<DomainRegion>?): DomainRegion {
            val range = function.body.textRange
            val scopes = callingScopes
                ?.sortedWith(scopeOrder)
                ?.distinctBy { Triple(it.domain, it.configurationType, it.root) }
            val primary = scopes?.firstOrNull() ?: innermostRegionAt(range.startOffset) ?: walkedRegions.first()
            val evidence = if (scopes == null) DomainEvidenceSource.UNKNOWN else DomainEvidenceSource.PARSED
            return DomainRegion(
                id = stableRegionId(
                    fileIdentity,
                    range.startOffset,
                    range.endOffset,
                    evidence.name,
                    "function:${primary.domain.name.lowercase()}",
                    primary.root.stableIdPart()
                ),
                location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset),
                domain = primary.domain,
                configurationType = primary.configurationType,
                root = primary.root,
                evidenceSource = evidence,
                callingScopes = scopes.orEmpty(),
                callersUnknown = scopes == null
            )
        }

        // Keep the primary scope stable when callers are reordered.
        private val scopeOrder: Comparator<DomainRegion> = compareBy(
            { region -> primaryDomainRank(region.domain) },
            { it.configurationType?.toDescriptionKeywordOrNull().orEmpty() },
            { it.root.stableIdPart() },
            { it.id }
        )

        private fun primaryDomainRank(domain: DomainKind): Int = when (domain) {
            DomainKind.SCRIPT -> 0
            DomainKind.CONFIGURATION -> 1
            DomainKind.DESCRIPTION -> 2
            DomainKind.UNKNOWN -> 3
        }
    }
}
