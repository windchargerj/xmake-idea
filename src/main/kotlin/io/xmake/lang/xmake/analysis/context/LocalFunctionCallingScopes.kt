package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaNameVisibilityResolver
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.argumentCall
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull

/** A function that is neither a scope callback nor a script callback: it runs in the scope of its caller. */
internal class LocalFunction(val body: LuaFunctionBody)

/** How the value of a function reaches the place it runs. */
internal sealed interface Use {
    data class Called(val call: LuaFunctionCall) : Use
    data class Argument(val call: LuaFunctionCall, val index: Int) : Use
    data object Unfollowed : Use
}

/** The scopes the local functions of a file run in: a function that is neither a scope callback
 *  nor a script callback runs where its callers run, so its use sites say which scopes those are. */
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
                        LuaNameVisibilityResolver.resolveLocal(identifier) === name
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

        /** A function starts with no scopes until one of its uses answers, and an unknown caller
         *  makes it unknown. A function no caller reaches stays unknown too, so the fixed point
         *  runs once with unknown callers propagated and once more after marking the unreached. */
        private fun resolveCallingScopes(
            usesByFunction: Map<LocalFunction, List<Use>>,
        ): Map<LocalFunction, List<DomainRegion>?> {
            var scopes: Map<LocalFunction, List<DomainRegion>?> = functions.associateWith { emptyList() }
            while (true) {
                while (true) {
                    val next = functions.associateWith { function ->
                        if (scopes.getValue(function) == null) {
                            null
                        } else {
                            computeScopes(usesByFunction.getValue(function), function, scopes)
                        }
                    }
                    if (next == scopes) break
                    scopes = next
                }
                val unreached = functions.filter { scopes[it]?.isEmpty() == true }
                if (unreached.isEmpty()) return scopes
                scopes = scopes + unreached.associateWith { null }
            }
        }

        private fun computeScopes(
            uses: List<Use>,
            function: LocalFunction,
            callingScopes: Map<LocalFunction, List<DomainRegion>?>,
        ): List<DomainRegion>? {
            val scopes = linkedSetOf<DomainRegion>()
            var unknown = false
            for (use in uses) {
                when (val useScopes = scopeOf(use, function, callingScopes)) {
                    null -> unknown = true
                    else -> scopes += useScopes
                }
            }
            return if (unknown) null else scopes.toList()
        }

        /** The scopes at a use of [function]; null where they are not known. */
        private fun scopeOf(
            use: Use,
            function: LocalFunction,
            callingScopes: Map<LocalFunction, List<DomainRegion>?>,
        ): List<DomainRegion>? = when (use) {
            Use.Unfollowed -> null
            is Use.Called -> scopeAt(use.call, function, callingScopes)
            is Use.Argument -> {
                val call = use.call.takeIf { !PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(it) }
                if (call == null) return scopeAt(use.call, function, callingScopes)
                val calleeName = call.calleeName
                val entry = calleeName?.let { ConfigurationEntryCallParser.parse(it, call, scopeKinds) }
                when {
                    entry != null && entry.opensConfigurationFrame && use.index == 1 ->
                        listOf(openedScope(entry.type, call))

                    call.registersScript() -> listOf(scriptScope(call))
                    else -> scopeAt(call, function, callingScopes)
                }
            }
        }

        private fun scopeAt(
            place: PsiElement,
            function: LocalFunction,
            callingScopes: Map<LocalFunction, List<DomainRegion>?>,
        ): List<DomainRegion>? {
            val offset = place.textRange.startOffset
            val enclosing = functions.lastOrNull { it.body.textRange.contains(offset) }
            val region = innermostRegionAt(offset)
            val regionStart = region?.rangeStartOffset
            if (enclosing == null || (regionStart != null && regionStart > enclosing.body.textRange.startOffset)) {
                return region?.let { listOf(it) }
            }
            return if (enclosing === function) emptyList() else callingScopes[enclosing]
        }

        private fun openedScope(type: ConfigurationDomainType, call: LuaFunctionCall): DomainRegion =
            DomainRegion(
                id = stableRegionId(fileIdentity, "function", type.toDescriptionKeywordOrNull() ?: "unknown", rootAt(call).stableIdPart()),
                location = fileIdentity.toSemanticLocation(call.textRange.startOffset, call.textRange.startOffset),
                domain = DomainKind.CONFIGURATION,
                configurationType = type,
                root = rootAt(call),
                evidenceSource = DomainEvidenceSource.PARSED
            )

        private fun scriptScope(call: LuaFunctionCall): DomainRegion =
            DomainRegion(
                id = stableRegionId(fileIdentity, "function", "script", rootAt(call).stableIdPart()),
                location = fileIdentity.toSemanticLocation(call.textRange.startOffset, call.textRange.startOffset),
                domain = DomainKind.SCRIPT,
                root = rootAt(call),
                evidenceSource = DomainEvidenceSource.PARSED
            )

        private fun rootAt(place: PsiElement): DomainRoot =
            innermostRegionAt(place.textRange.startOffset)?.root ?: DomainRoot.Global

        private fun innermostRegionAt(offset: Int): DomainRegion? =
            DomainRegionSelection.regionsAt(walkedRegions, offset, fileLength).firstOrNull()

        private fun functionRegion(function: LocalFunction, callingScopes: List<DomainRegion>?): DomainRegion {
            val range = function.body.textRange
            val scopes = callingScopes?.distinctBy { Triple(it.domain, it.configurationType, it.root) }
            val primary = scopes?.firstOrNull() ?: innermostRegionAt(range.startOffset) ?: walkedRegions.first()
            return DomainRegion(
                id = stableRegionId(
                    fileIdentity,
                    range.startOffset,
                    range.endOffset,
                    if (scopes == null) "UNKNOWN" else "PARSED",
                    "function:${primary.domain.name.lowercase()}",
                    primary.root.stableIdPart()
                ),
                location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset),
                domain = primary.domain,
                configurationType = primary.configurationType,
                root = primary.root,
                evidenceSource = if (scopes == null) DomainEvidenceSource.UNKNOWN else DomainEvidenceSource.PARSED,
                callingScopes = scopes.orEmpty(),
                callersUnknown = scopes == null
            )
        }
    }
}
