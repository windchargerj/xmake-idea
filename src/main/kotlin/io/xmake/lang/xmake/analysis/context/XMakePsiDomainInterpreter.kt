package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.location.semanticFileIdentity
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.analysis.lookup.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import io.xmake.lang.xmake.language.source.TextSpan
import java.util.ArrayDeque

internal object XMakePsiDomainInterpreter {

    fun interpret(file: PsiFile, scopeKinds: Collection<String> = emptyList()): PsiScopeSnapshot =
        Interpreter(file, scopeKinds).build()

    private class Interpreter(
        private val file: PsiFile,
        private val scopeKinds: Collection<String>,
    ) {
        private val fileIdentity = file.semanticFileIdentity().value
        private val regions = mutableListOf<DomainRegion>()
        private val issues = mutableListOf<DescriptionScopeIssue>()
        private val scriptContextRegions = mutableListOf<PsiScriptContextRegion>()
        private val functions = mutableListOf<LocalFunction>()

        // Entries replace the current configuration. Only namespaces save one to restore later.
        private var activeConfiguration: ConfigurationScope? = null
        private var namespaces = ArrayDeque<NamespaceLayer>()
        private val namespaceRoot: DomainRoot get() = namespaces.peekLast()?.namespace ?: DomainRoot.Global
        private var branch: BranchProjection? = null

        fun build(): PsiScopeSnapshot {
            regions += globalRegion()
            val block = PsiTreeUtil.findChildOfType(file, LuaBlock::class.java) ?: return snapshot()
            walkChildren(block)
            finishScopes(startOffset = 0, endOffset = file.textLength)

            // Call sites can supply a function's domain only once all file regions are known.
            regions += LocalFunctionCallingScopes.regionsToAdd(
                functions = functions,
                walkedRegions = regions,
                fileIdentity = fileIdentity,
                scopeKinds = scopeKinds,
                fileLength = file.textLength
            )
            return snapshot()
        }

        private fun globalRegion() = DomainRegion(
            id = stableRegionId(fileIdentity, 0, file.textLength, "PARSED", "description", "global"),
            location = fileIdentity.toSemanticLocation(0, file.textLength),
            lookupView = ApiLookupView.DESCRIPTION_GLOBAL_ROOT,
            evidenceSource = DomainEvidenceSource.PARSED
        )

        private fun snapshot(): PsiScopeSnapshot {
            val scripts = scriptContextRegions.sortedBy { it.range.startOffset }
            val scope = FileScope(
                fileIdentity = FileIdentity(fileIdentity),
                regions = regions.sortedWith(compareBy({ it.rangeStartOffset ?: 0 }, { it.rangeEndOffset ?: 0 })),
                scriptSearchRootRanges = scripts.map { it.range.toTextSpan() },
                issues = issues.sortedBy { it.location?.rangeStartOffset ?: 0 }
            )
            return PsiScopeSnapshot(scope, scripts)
        }

        private enum class WalkMode { DESCRIPTION, CALLBACKS_ONLY, SCRIPT }

        private fun walkChildren(element: PsiElement, mode: WalkMode = WalkMode.DESCRIPTION) {
            for (child in element.children) {
                ProgressManager.checkCanceled()
                when {
                    child is LuaStatement && mode == WalkMode.DESCRIPTION -> walkStatement(child)
                    child is LuaFunctionBody -> walkFunctionBody(child, mode)
                    else -> walkChildren(child, mode)
                }
            }
        }

        private fun walkStatement(statement: LuaStatement) {
            when (val flow = LuaLiteralBranches.of(statement)) {
                LuaLiteralBranches.Unconditional -> walkDescriptionStatement(statement)
                is LuaLiteralBranches.If -> walkIf(statement, flow)
                LuaLiteralBranches.Uncertain -> {
                    val skipped = branchOutcome()
                    val executed = walkPossibleBranch(statement)
                    mergeBranches(listOf(skipped, executed), statement.textRange.endOffset)
                }
            }
        }

        private fun walkDescriptionStatement(statement: LuaStatement) {
            val call = statement.call?.takeIf { it.isXMakeCallCandidate() }
            val callee = call?.calledFunction ?: return walkChildren(statement)
            val range = statement.textRange
            when (val scope = DescriptionScopeCallClassifier.classify(callee.name, scopeKinds)) {
                is DescriptionScopeCall.ConfigurationEntry -> {
                    val entry = ConfigurationEntryCallParser.parse(scope, callee.name, call)
                    entry.entryIssueMessage?.let { reportIssue(callee, it) }
                    if (!entry.opensScope) return walkChildren(statement)

                    replaceConfiguration(range.startOffset, setOf(entry.scopeKind), entry.isRecoveredScope)
                    walkChildren(statement)
                    if (entry.closesScopeOnReturn) clearConfiguration(range.endOffset)
                }

                is DescriptionScopeCall.ConfigurationEnd -> {
                    walkChildren(statement)
                    val configuration = activeConfiguration ?: return reportUnmatched(callee)
                    // Even a mismatched end clears the active configuration.
                    if (scope.scopeKind !in configuration.possibleKinds) reportUnmatched(callee)
                    clearConfiguration(range.endOffset)
                }

                DescriptionScopeCall.NamespaceEntry -> {
                    enterNamespace(call, range.startOffset)
                    val hasBody = LuaCallArgumentShapes.argumentKind(call, 1) == LuaCallArgumentKind.FUNCTION
                    walkChildren(statement)
                    if (hasBody) closeTopNamespace(range.endOffset)
                }

                DescriptionScopeCall.NamespaceEnd -> {
                    walkChildren(statement)
                    if (namespaces.isEmpty()) return reportUnmatched(callee)
                    // namespace_end() belongs to the namespace, outside its last configuration.
                    closeTopNamespace(range.endOffset, configurationEnd = range.startOffset)
                }

                null -> walkChildren(statement)
            }
        }

        private fun replaceConfiguration(
            startOffset: Int,
            possibleKinds: Set<ConfigurationScopeKind>,
            recovered: Boolean,
        ) {
            clearConfiguration(startOffset)
            activeConfiguration = ConfigurationScope(
                startOffset = startOffset,
                possibleKinds = possibleKinds,
                namespaceRoot = namespaceRoot,
                source = if (recovered) DomainEvidenceSource.RECOVERED else DomainEvidenceSource.PARSED
            )
        }

        private fun clearConfiguration(endOffset: Int) {
            val projection = branch
            if (projection != null) {
                projection.projectUntil(endOffset)
            } else {
                activeConfiguration?.let { regions += it.toRegion(fileIdentity, endOffset) }
            }
            activeConfiguration = null
        }

        private fun enterNamespace(call: LuaFunctionCall, startOffset: Int) {
            branch?.projectUntil(startOffset)
            val name = DomainRegionCalls.declaredName(call)
            val namespace = DomainRoot.Namespace(
                parent = namespaceRoot,
                name = name,
                identity = name ?: "<dynamic>@$startOffset"
            )
            namespaces.addLast(NamespaceLayer(startOffset, namespace, savedConfiguration = activeConfiguration))
            activeConfiguration = null
        }

        private fun closeTopNamespace(endOffset: Int, configurationEnd: Int = endOffset) {
            // A namespace callback can already have closed itself.
            if (namespaces.isEmpty()) return
            clearConfiguration(configurationEnd)
            branch?.projectUntil(endOffset)
            val layer = namespaces.removeLast()
            if (branch == null) regions += layer.toRegion(fileIdentity, endOffset)
            activeConfiguration = layer.savedConfiguration
        }

        // At EOF or the end of a function, each saved scope encloses the namespaces it outlived.
        private fun finishScopes(startOffset: Int, endOffset: Int) {
            while (namespaces.isNotEmpty() && namespaces.last.startOffset >= startOffset) {
                closeTopNamespace(endOffset)
            }
            clearConfiguration(endOffset)
        }

        private fun reportUnmatched(callee: LuaIdentifier) {
            val domain = when (val scope = activeConfiguration) {
                null -> if (namespaces.isEmpty()) "Description domain (global)" else "Description domain (namespace)"
                else -> "configuration domain (${scope.kindNames.joinToString(" or ")})"
            }
            reportIssue(callee, "Unmatched '${callee.name}'; current domain is $domain.")
        }

        private fun reportIssue(callee: LuaIdentifier, message: String) {
            // A branch that may never run cannot prove a pairing error.
            if (branch != null) return
            val range = callee.textRange
            issues += DescriptionScopeIssue(
                severity = DescriptionScopeIssue.Severity.ERROR,
                message = message,
                location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset)
            )
        }

        private fun walkFunctionBody(body: LuaFunctionBody, mode: WalkMode) {
            val block = PsiTreeUtil.getChildOfType(body, LuaBlock::class.java) ?: return
            // Inside a hook, even a call spelled target(...) is ordinary Lua.
            if (mode == WalkMode.SCRIPT) return walkLocalFunction(body, block, WalkMode.CALLBACKS_ONLY)

            when (val role = XMakeCallbackRoles.of(body, scopeKinds)) {
                is XMakeCallbackRole.DescriptionBody -> walkChildren(block, mode)
                is XMakeCallbackRole.ScriptHook -> walkScriptHook(body, block)
                is XMakeCallbackRole.PlainFunction -> {
                    val bodyMode = if (role.ignoredByEntry) WalkMode.CALLBACKS_ONLY else mode
                    walkLocalFunction(body, block, bodyMode)
                }
            }
        }

        private fun walkScriptHook(body: LuaFunctionBody, block: LuaBlock) {
            val range = body.textRange
            scriptContextRegions += PsiScriptContextRegion.from(range, block)
            regions += DomainRegion(
                id = stableRegionId(
                    fileIdentity, range.startOffset, range.endOffset, "PARSED", "script", namespaceRoot.stableIdPart()
                ),
                location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset),
                lookupView = ApiLookupView.Direct(ExecutionScope.Script(namespaceRoot)),
                evidenceSource = DomainEvidenceSource.PARSED
            )
            walkChildren(block, WalkMode.SCRIPT)
        }

        private fun walkLocalFunction(body: LuaFunctionBody, block: LuaBlock, mode: WalkMode) {
            scriptContextRegions += PsiScriptContextRegion.from(body.textRange, block)
            functions += LocalFunction(body)

            // Keep the definition's namespace. Call sites supply the function's configuration later.
            withSavedScopes {
                val range = block.textRange
                activeConfiguration = null
                if (branch != null) branch = BranchProjection(range.startOffset)
                walkChildren(block, mode)
                finishScopes(range.startOffset, range.endOffset)
            }
        }

        private fun walkIf(statement: LuaStatement, flow: LuaLiteralBranches.If) {
            flow.conditionsEvaluatedOnEveryLoad.forEach { walkChildren(it, WalkMode.CALLBACKS_ONLY) }
            flow.blockThatAlwaysRuns?.let { return walkChildren(it) }

            val outcomes = mutableListOf<BranchOutcome>()
            for (path in flow.branches) {
                if (path.verdict == LuaLiteralBranches.Verdict.MAYBE) outcomes += walkPossibleBranch(path.block)
            }
            if (flow.canSkipAll) outcomes += branchOutcome()
            mergeBranches(outcomes, statement.textRange.endOffset)
        }

        private class BranchOutcome(val inheritedDepth: Int, val configuration: ConfigurationScope?)

        private fun branchOutcome() = BranchOutcome(namespaces.size, activeConfiguration)

        private fun walkPossibleBranch(element: PsiElement): BranchOutcome = withSavedScopes {
            val range = element.textRange
            branch = BranchProjection(range.startOffset)
            walkChildren(element)
            branch?.projectUntil(range.endOffset)

            // Branch-local namespaces have already been projected. Only inherited layers reach the join.
            while (namespaces.isNotEmpty() && namespaces.last.startOffset >= range.startOffset) {
                activeConfiguration = namespaces.removeLast().savedConfiguration
            }
            branchOutcome()
        }

        private inline fun <T> withSavedScopes(walk: () -> T): T {
            val savedConfiguration = activeConfiguration
            val savedNamespaces = namespaces
            val savedBranch = branch
            namespaces = ArrayDeque(savedNamespaces)
            return try {
                walk()
            } finally {
                activeConfiguration = savedConfiguration
                namespaces = savedNamespaces
                branch = savedBranch
            }
        }

        private fun mergeBranches(outcomes: List<BranchOutcome>, joinOffset: Int) {
            // Close only the inherited namespaces that every path closed.
            val depth = outcomes.maxOf { it.inheritedDepth }
            while (namespaces.size > depth) closeTopNamespace(joinOffset)

            val configurations = outcomes.mapNotNull { path ->
                // A path that left this namespace cannot supply its configuration.
                if (path.inheritedDepth == depth) path.configuration else activeConfiguration
            }
            if (configurations.isEmpty()) return clearConfiguration(joinOffset)
            if (configurations.all { it === activeConfiguration }) return

            replaceConfiguration(
                startOffset = joinOffset,
                possibleKinds = configurations.flatMapTo(linkedSetOf()) { it.possibleKinds },
                recovered = configurations.any { it.source == DomainEvidenceSource.RECOVERED }
            )
        }

        /** Emit only changes within this path. The enclosing walk already covers inherited scopes. */
        private inner class BranchProjection(private var segmentStart: Int) {
            private val inheritedConfiguration = activeConfiguration
            private val inheritedNamespace = namespaces.peekLast()

            fun projectUntil(endOffset: Int) {
                val start = segmentStart
                if (endOffset <= start) return
                segmentStart = endOffset
                if (activeConfiguration === inheritedConfiguration && namespaces.peekLast() === inheritedNamespace) return

                regions += activeConfiguration?.toRegion(fileIdentity, endOffset, start)
                    ?: DomainRegion(
                        id = stableRegionId(fileIdentity, "branch", start, endOffset, namespaceRoot.stableIdPart()),
                        location = fileIdentity.toSemanticLocation(start, endOffset),
                        lookupView = ApiLookupView.Direct(ExecutionScope.Description(namespaceRoot)),
                        evidenceSource = DomainEvidenceSource.PARSED
                    )
            }
        }
    }

    private class ConfigurationScope(
        val startOffset: Int,
        val possibleKinds: Set<ConfigurationScopeKind>,
        val namespaceRoot: DomainRoot,
        val source: DomainEvidenceSource,
    ) {
        val kindNames: List<String> get() = possibleKinds.map { it.toDescriptionKeyword() }.sorted()

        fun toRegion(fileIdentity: String, endOffset: Int, start: Int = startOffset): DomainRegion {
            val end = endOffset.coerceAtLeast(start)
            return DomainRegion(
                id = stableRegionId(
                    fileIdentity, "configuration", start, end, source.name,
                    "configuration:${kindNames.joinToString("|")}", namespaceRoot.stableIdPart()
                ),
                location = fileIdentity.toSemanticLocation(start, end),
                lookupView = ApiLookupView.Direct(ExecutionScope.Configuration(possibleKinds, namespaceRoot)),
                evidenceSource = source
            )
        }
    }

    private class NamespaceLayer(
        val startOffset: Int,
        val namespace: DomainRoot.Namespace,
        val savedConfiguration: ConfigurationScope?,
    ) {
        fun toRegion(fileIdentity: String, endOffset: Int): DomainRegion {
            val end = endOffset.coerceAtLeast(startOffset)
            return DomainRegion(
                id = stableRegionId(fileIdentity, "namespace", startOffset, end, "PARSED", "description", namespace.stableIdPart()),
                location = fileIdentity.toSemanticLocation(startOffset, end),
                lookupView = ApiLookupView.Direct(ExecutionScope.Description(namespace)),
                evidenceSource = DomainEvidenceSource.PARSED
            )
        }
    }
}

internal fun stableRegionId(vararg parts: Any?): String =
    parts.joinToString(":") { it?.toString() ?: "?" }

internal fun String.toSemanticLocation(startOffset: Int, endOffset: Int): SemanticLocation =
    SemanticLocation(
        fileIdentity = FileIdentity(this),
        offset = startOffset,
        rangeStartOffset = startOffset,
        rangeEndOffset = endOffset
    )

internal fun DomainRoot.stableIdPart(): String = when (this) {
    DomainRoot.Global -> "global"
    is DomainRoot.Namespace -> "namespace:${identityPath.joinToString("/")}"
    DomainRoot.Unknown -> "unknown"
}

private fun TextRange.toTextSpan(): TextSpan =
    TextSpan(startOffset, endOffset)
