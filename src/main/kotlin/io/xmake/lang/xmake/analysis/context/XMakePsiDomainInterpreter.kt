package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaNameVisibilityResolver
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.shape.LuaCallArgumentKind
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.lua.psi.shape.argumentCall
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.analysis.location.semanticFileIdentity
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.description.scope.XMakeConfigurationEntryCall
import io.xmake.lang.xmake.description.scope.isScriptRegistration
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import io.xmake.lang.xmake.language.source.TextSpan
import java.util.ArrayDeque

internal object XMakePsiDomainInterpreter {

    fun interpret(file: PsiFile, scopeKinds: Collection<String> = emptyList()): PsiDomainFileModel =
        Interpreter(file, scopeKinds).build()

    private class Interpreter(
        private val file: PsiFile,
        private val scopeKinds: Collection<String>,
    ) {
        private val fileIdentity: String = file.semanticFileIdentity().value

        private val regions = mutableListOf(
            DomainRegion(
                id = stableRegionId(fileIdentity, 0, file.textLength, "PARSED", "description", "global"),
                location = fileIdentity.toSemanticLocation(0, file.textLength),
                domain = DomainKind.DESCRIPTION,
                root = DomainRoot.Global,
                evidenceSource = DomainEvidenceSource.PARSED
            )
        )
        private val issues = mutableListOf<DescriptionScopeIssue>()
        private val scriptContextRegions = mutableListOf<PsiScriptContextRegion>()
        private val openFrames = ArrayDeque<OpenDescriptionFrame>()
        private val functions = mutableListOf<LocalFunction>()

        fun build(): PsiDomainFileModel {
            val rootBlock = PsiTreeUtil.findChildOfType(file, LuaBlock::class.java)
                ?: return PsiDomainFileModel(
                    fileScope = FileScope(fileIdentity = FileIdentity(fileIdentity), regions = regions, issues = issues),
                    scriptContextRegions = emptyList()
                )

            walkChildren(rootBlock, Phase.DESCRIPTION)
            closeUnclosedFrames()
            regions += LocalFunctionCallingScopes.regionsToAdd(
                functions = functions,
                walkedRegions = regions,
                fileIdentity = fileIdentity,
                scopeKinds = scopeKinds,
                fileLength = file.textLength
            )

            return PsiDomainFileModel(
                fileScope = FileScope(
                    fileIdentity = FileIdentity(fileIdentity),
                    regions = regions.sortedWith(
                        compareBy<DomainRegion>(
                            { it.location?.rangeStartOffset ?: 0 },
                            { (it.location?.rangeEndOffset ?: 0) - (it.location?.rangeStartOffset ?: 0) }
                        )
                    ),
                    scriptSearchRootRanges = scriptContextRegions.map { it.range.toTextSpan() }.sortedBy { it.startOffset },
                    issues = issues.sortedBy { it.location?.rangeStartOffset ?: 0 }
                ),
                scriptContextRegions = scriptContextRegions.sortedBy { it.range.startOffset }
            )
        }

        private fun walkStatement(statement: LuaStatement, phase: Phase) {
            val call = statement.call?.takeIf { !PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(it) }
            val identifier = call?.calledFunction
            val functionName = identifier?.name
            val isDescriptionPhase = phase == Phase.DESCRIPTION

            val openedDescriptionEntry = if (isDescriptionPhase) {
                openDescriptionFrame(statement, call, identifier, functionName)
            } else {
                null
            }

            walkChildren(statement, phase)

            if (!isDescriptionPhase || functionName == null) {
                return
            }

            val shouldSelfCloseConfiguration =
                openedDescriptionEntry != null &&
                    openedDescriptionEntry.opensConfigurationFrame &&
                    (DescriptionScopeCallClassifier.classify(functionName, scopeKinds)
                        is DescriptionScopeCall.ConfigurationEntry) &&
                    openedDescriptionEntry.isSelfClosingConfiguration
            val shouldSelfCloseNamespace =
                (DescriptionScopeCallClassifier.classify(functionName)
                    is DescriptionScopeCall.NamespaceEntry) &&
                    isSelfClosingNamespaceEntry(call)

            when {
                isDescriptionStructureEndFunction(functionName) ->
                    closeMatchingDescriptionFrame(statement, identifier, functionName)

                shouldSelfCloseConfiguration ->
                    closeTopDescriptionFrame(statement.textRange.endOffset)

                shouldSelfCloseNamespace ->
                    closeCurrentNamespace(statement.textRange.endOffset)
            }
        }

        private fun walkChildren(element: PsiElement, phase: Phase) {
            element.children.forEach { child ->
                when (child) {
                    is LuaStatement -> walkStatement(child, phase)
                    is LuaFunctionBody -> walkFunctionBody(child, phase)
                    else -> walkChildren(child, phase)
                }
            }
        }

        private fun walkFunctionBody(functionBody: LuaFunctionBody, outerPhase: Phase) {
            val block = PsiTreeUtil.getChildOfType(functionBody, LuaBlock::class.java) ?: return
            if (outerPhase == Phase.DESCRIPTION && isDescriptionDomainFunctionBody(functionBody)) {
                walkChildren(block, Phase.DESCRIPTION)
                return
            }

            val range = functionBody.textRange
            scriptContextRegions += PsiScriptContextRegion.from(range, block)
            if (outerPhase == Phase.DESCRIPTION && isScriptCallback(functionBody)) {
                regions += DomainRegion(
                    id = stableRegionId(fileIdentity, range.startOffset, range.endOffset, "PARSED", "script", currentRoot().stableIdPart()),
                    location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset),
                    domain = DomainKind.SCRIPT,
                    root = currentRoot(),
                    evidenceSource = DomainEvidenceSource.PARSED
                )
                walkChildren(block, Phase.SCRIPT)
                return
            }

            functions += LocalFunction(functionBody)
            walkInOwnFrames(block)
        }

        private fun openDescriptionFrame(
            statement: LuaStatement,
            call: LuaFunctionCall?,
            identifier: LuaIdentifier?,
            functionName: String?
        ): XMakeConfigurationEntryCall? {
            if (functionName == null || !isDescriptionStructureEntryFunction(functionName)) {
                return null
            }

            if (DescriptionScopeCallClassifier.classify(functionName) is DescriptionScopeCall.NamespaceEntry) {
                val namespaceName = call
                    ?.let(LuaCallArgumentShapes::firstStaticStringArgument)
                    ?.takeIf { it.isNotBlank() }
                openFrames.addLast(
                    OpenDescriptionFrame.Namespace(
                        startOffset = statement.textRange.startOffset,
                        root = DomainRoot.Namespace(
                            parent = currentRoot(),
                            name = namespaceName,
                            identity = namespaceName ?: dynamicNamespaceIdentity(statement.textRange.startOffset)
                        )
                    )
                )
                return null
            }

            val entryCall = ConfigurationEntryCallParser.parse(functionName, call, scopeKinds) ?: return null
            entryCall.entryIssueMessage?.let { message ->
                val range = identifier?.textRange ?: statement.textRange
                issues += DescriptionScopeIssue(
                    severity = DescriptionScopeIssue.Severity.ERROR,
                    message = message,
                    location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset)
                )
            }

            if (!entryCall.opensConfigurationFrame) {
                return entryCall
            }
            closeOpenConfiguration(statement.textRange.startOffset)
            openFrames.addLast(
                OpenDescriptionFrame.Configuration(
                    startOffset = statement.textRange.startOffset,
                    type = entryCall.type,
                    root = currentRoot(),
                    source = if (entryCall.usesRecoveryFrame) DomainEvidenceSource.RECOVERED else DomainEvidenceSource.PARSED
                )
            )
            return entryCall
        }

        private fun closeMatchingDescriptionFrame(
            statement: LuaStatement,
            identifier: LuaIdentifier?,
            functionName: String
        ) {
            if (DescriptionScopeCallClassifier.classify(functionName) is DescriptionScopeCall.NamespaceEnd) {
                closeMatchingNamespaceFrame(statement, identifier, functionName)
                return
            }

            val currentFrame = openFrames.lastOrNull()
            val matches = when {
                currentFrame is OpenDescriptionFrame.Configuration ->
                    DescriptionScopeCallClassifier.classify(functionName, scopeKinds) ==
                        DescriptionScopeCall.ConfigurationEnd(currentFrame.type)

                else -> false
            }

            if (matches) {
                closeTopDescriptionFrame(statement.textRange.endOffset)
                return
            }

            val range = identifier?.textRange ?: statement.textRange
            issues += DescriptionScopeIssue(
                severity = DescriptionScopeIssue.Severity.ERROR,
                message = "Unmatched '$functionName'; current domain is ${describeCurrentDomain()}.",
                location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset)
            )
        }

        private fun closeMatchingNamespaceFrame(
            statement: LuaStatement,
            identifier: LuaIdentifier?,
            functionName: String
        ) {
            if (openFrames.none { it is OpenDescriptionFrame.Namespace }) {
                val range = identifier?.textRange ?: statement.textRange
                issues += DescriptionScopeIssue(
                    severity = DescriptionScopeIssue.Severity.ERROR,
                    message = "Unmatched '$functionName'; current domain is ${describeCurrentDomain()}.",
                    location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset)
                )
                return
            }

            closeOpenConfigurations(statement.textRange.startOffset)
            closeTopDescriptionFrame(statement.textRange.endOffset)
        }

        private fun closeOpenConfiguration(endOffset: Int) {
            if (openFrames.lastOrNull() is OpenDescriptionFrame.Configuration) {
                closeTopDescriptionFrame(endOffset)
            }
        }

        private fun closeOpenConfigurations(endOffset: Int) {
            while (openFrames.lastOrNull() is OpenDescriptionFrame.Configuration) {
                closeTopDescriptionFrame(endOffset)
            }
        }

        private fun closeCurrentNamespace(endOffset: Int) {
            closeOpenConfigurations(endOffset)
            if (openFrames.lastOrNull() is OpenDescriptionFrame.Namespace) {
                closeTopDescriptionFrame(endOffset)
            }
        }

        private fun closeTopDescriptionFrame(endOffset: Int) {
            if (openFrames.isEmpty()) {
                return
            }
            val frame = openFrames.removeLast()
            regions += frame.toRegion(fileIdentity, endOffset)
        }

        /** xmake says nothing of a namespace left open where the file ends, so no issue is
         *  raised for one here. */
        private fun closeUnclosedFrames() {
            while (openFrames.isNotEmpty()) {
                regions += openFrames.removeLast().toRegion(fileIdentity, file.textLength)
            }
        }

        private fun currentRoot(): DomainRoot =
            openFrames.lastOrNull { it is OpenDescriptionFrame.Namespace }?.root ?: DomainRoot.Global

        private fun describeCurrentDomain(): String {
            val currentFrame = openFrames.lastOrNull()
            return when (currentFrame) {
                is OpenDescriptionFrame.Configuration -> "configuration domain (${currentFrame.type.toDescriptionKeyword()})"
                is OpenDescriptionFrame.Namespace -> "Description domain (namespace)"
                null -> "Description domain (global)"
            }
        }

        private fun isDescriptionStructureEntryFunction(functionName: String): Boolean =
            DescriptionScopeCallClassifier.isStructuralEntry(functionName, scopeKinds)

        private fun isDescriptionStructureEndFunction(functionName: String): Boolean =
            DescriptionScopeCallClassifier.isStructuralEnd(functionName, scopeKinds)

        private fun isSelfClosingNamespaceEntry(functionCall: LuaFunctionCall?): Boolean =
            functionCall?.let { LuaCallArgumentShapes.argumentKind(it, 1) } == LuaCallArgumentKind.FUNCTION

        private fun dynamicNamespaceIdentity(startOffset: Int): String =
            "<dynamic>@$startOffset"

        private fun isDescriptionDomainFunctionBody(functionBody: LuaFunctionBody): Boolean {
            val functionCall = PsiTreeUtil.getParentOfType(functionBody, LuaFunctionCall::class.java) ?: return false
            if (PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(functionCall)) return false
            val calledName = functionCall.calleeName ?: return false
            if (DescriptionScopeCallClassifier.classify(calledName) is DescriptionScopeCall.NamespaceEntry) {
                return LuaCallArgumentShapes.hasArgumentWhoseFirstFunctionBodyIs(functionCall, functionBody)
            }
            val entryCall = ConfigurationEntryCallParser.parse(calledName, functionCall, scopeKinds) ?: return false
            if (!entryCall.opensConfigurationFrame) return false
            return LuaCallArgumentShapes.hasArgumentWhoseFirstFunctionBodyIs(functionCall, functionBody)
        }

        private fun walkInOwnFrames(block: LuaBlock) {
            val enclosingFrames = ArrayDeque(openFrames)
            openFrames.removeAll { it is OpenDescriptionFrame.Configuration }
            walkChildren(block, Phase.DESCRIPTION)
            closeOpenConfigurations(block.textRange.endOffset)
            openFrames.clear()
            openFrames.addAll(enclosingFrames)
        }

        private fun isScriptCallback(functionBody: LuaFunctionBody): Boolean {
            val call = functionBody.argumentCall() ?: return false
            if (PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(call)) return false
            return LuaCallArgumentShapes.hasArgumentWhoseFirstFunctionBodyIs(call, functionBody) &&
                call.registersScript()
        }
    }

    private enum class Phase {
        DESCRIPTION,
        SCRIPT
    }

    private sealed interface OpenDescriptionFrame {
        val startOffset: Int
        val root: DomainRoot

        fun toRegion(fileIdentity: String, endOffset: Int): DomainRegion

        data class Namespace(
            override val startOffset: Int,
            override val root: DomainRoot
        ) : OpenDescriptionFrame {
            override fun toRegion(fileIdentity: String, endOffset: Int): DomainRegion =
                DomainRegion(
                    id = stableRegionId(fileIdentity, "namespace", startOffset, endOffset.coerceAtLeast(startOffset), "PARSED", "description", root.stableIdPart()),
                    location = fileIdentity.toSemanticLocation(startOffset, endOffset.coerceAtLeast(startOffset)),
                    domain = DomainKind.DESCRIPTION,
                    root = root,
                    evidenceSource = DomainEvidenceSource.PARSED
                )
        }

        data class Configuration(
            override val startOffset: Int,
            val type: ConfigurationDomainType,
            override val root: DomainRoot,
            val source: DomainEvidenceSource = DomainEvidenceSource.PARSED
        ) : OpenDescriptionFrame {
            override fun toRegion(fileIdentity: String, endOffset: Int): DomainRegion =
                DomainRegion(
                    id = stableRegionId(
                        fileIdentity,
                        "configuration",
                        startOffset,
                        endOffset.coerceAtLeast(startOffset),
                        source.name,
                        "configuration:${type.toDescriptionKeywordOrNull() ?: "unknown"}",
                        root.stableIdPart()
                    ),
                    location = fileIdentity.toSemanticLocation(startOffset, endOffset.coerceAtLeast(startOffset)),
                    domain = DomainKind.CONFIGURATION,
                    configurationType = type,
                    root = root,
                    evidenceSource = source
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

/** Whether this call registers a script callback: an `on_`/`before_`/`after_` API that no
 *  local declaration of the same name shadows. */
internal fun LuaFunctionCall.registersScript(): Boolean {
    val callee = calledFunction ?: return false
    return !LuaIdentifierRoles.isMemberName(callee) &&
        isScriptRegistration(callee.name) &&
        LuaNameVisibilityResolver.resolveLocal(callee) == null
}

private fun TextRange.toTextSpan(): TextSpan =
    TextSpan(startOffset, endOffset)
