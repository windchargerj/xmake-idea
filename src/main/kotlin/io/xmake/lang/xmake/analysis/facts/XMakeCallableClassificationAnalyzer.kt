package io.xmake.lang.xmake.analysis.facts

import com.intellij.openapi.application.ReadAction
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxKind
import io.xmake.lang.lua.analysis.calls.LuaIncompleteMemberAccess
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.analysis.calls.isEditorRecoveryCallHead
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysis
import io.xmake.lang.xmake.analysis.classification.call.CallAnalysisSource
import io.xmake.lang.xmake.analysis.classification.call.CallableClassificationMapping
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.identifier.qualifiedMemberCall
import io.xmake.lang.xmake.analysis.resolution.identifier.visibleModuleFunctionSelector
import io.xmake.lang.xmake.analysis.resolution.member.XMakeCallKnownnessRules
import io.xmake.lang.xmake.analysis.resolution.member.XMakeMemberCallResolver
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

internal object XMakeCallableClassificationAnalyzer {

    fun analyzeEditorRecoveryCallHead(element: LuaIdentifier): CallAnalysis? =
        analyze(element, CallAnalysisSource.EDITOR_RECOVERY)

    fun analyzeDirectCall(element: LuaIdentifier, callKind: LuaCallSyntaxKind): CallAnalysis? =
        analyze(element, CallAnalysisSource.STABLE_PSI, callKind)

    internal fun allowsDescriptionScopeCallClassification(currentScope: DomainKind): Boolean =
        currentScope == DomainKind.DESCRIPTION || currentScope == DomainKind.CONFIGURATION

    private fun analyze(
        element: LuaIdentifier,
        source: CallAnalysisSource,
        callKind: LuaCallSyntaxKind? = null
    ): CallAnalysis? =
        ReadAction.computeBlocking<CallAnalysis?, RuntimeException> {
            val apiContext = PsiApiLookupContext.forIdentifier(element)
            when (source) {
                CallAnalysisSource.STABLE_PSI -> directCallClassification(element, callKind, apiContext)
                CallAnalysisSource.EDITOR_RECOVERY -> recoveredCallClassification(element, apiContext)
            }
        }

    /** The classification of a call written out in full: the member call its receiver resolves
     *  to, or the API the name itself stands for. A member call answers for itself; the name of
     *  a call that is no member call, or of one whose member answers nothing, classifies
     *  unqualified. */
    private fun directCallClassification(
        element: LuaIdentifier,
        callKind: LuaCallSyntaxKind?,
        apiContext: ApiLookupView
    ): CallAnalysis? {
        val file = element.containingFile as? XMakeFile
        val memberResolution = XMakeMemberCallResolver.resolveDirectMemberCall(element, apiContext, file)
        memberResolution?.knownXMakeOverlayKind
            ?.let { return CallAnalysis(kind = it, source = CallAnalysisSource.STABLE_PSI) }

        if (memberResolution == null && qualifiedModuleCallKnown(element, apiContext, file)) {
            return CallAnalysis(
                kind = XMakeOverlayIdentifierClassification.MODULE_CALL,
                source = CallAnalysisSource.STABLE_PSI
            )
        }

        if (callKind == LuaCallSyntaxKind.MemberCall) {
            return null
        }
        return unqualifiedCallClassification(element, apiContext, CallAnalysisSource.STABLE_PSI)
    }

    /** Whether the member call the identifier names through its qualified path reaches a module
     *  function the project knows. */
    private fun qualifiedModuleCallKnown(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
        file: XMakeFile?
    ): Boolean {
        val selector = element.qualifiedMemberCall(apiContext)
            ?.let { element.visibleModuleFunctionSelector(it, apiContext) }
            ?: return false
        return XMakeCallKnownnessRules.isQualifiedCallKnown(element.project.xmakeApi, selector, apiContext, file)
    }

    /** The classification of a call the editor recovers around: a half-written member access,
     *  or the head of a call the text left incomplete. A recovered member access answers for
     *  itself; the head of a call classifies unqualified. */
    private fun recoveredCallClassification(
        element: LuaIdentifier,
        apiContext: ApiLookupView
    ): CallAnalysis? {
        val memberAccess = LuaMemberAccessDetector.findIncompleteMemberAccess(element)
        if (memberAccess != null) {
            val kind = resolveEditorRecoveryMemberCallType(
                element = element,
                memberAccess = memberAccess,
                context = apiContext,
                file = element.containingFile as? XMakeFile
            )
            return kind?.let { CallAnalysis(kind = it, source = CallAnalysisSource.EDITOR_RECOVERY) }
        }
        if (!element.isEditorRecoveryCallHead) {
            return null
        }
        return unqualifiedCallClassification(element, apiContext, CallAnalysisSource.EDITOR_RECOVERY)
    }

    /** The classification of a name that no member call answers for: what the symbol it names
     *  says, the structural call of the scope it is written in, then the API it stands for. */
    private fun unqualifiedCallClassification(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
        source: CallAnalysisSource
    ): CallAnalysis? {
        val api = element.project.xmakeApi
        val name = element.name
        val visibleSymbol = VisibleSymbolResolver.resolve(element, apiContext)
        visibleSymbolAnswerFor(visibleSymbol, source)?.let { return it }

        if (visibleSymbol.shadowsDescriptionScopeCallName()) {
            return null
        }

        if (allowsDescriptionScopeCallClassification(apiContext.domain)) {
            DescriptionScopeCallClassifier.classify(name, api.projectScopeKinds)?.let { structuralCall ->
                return CallAnalysis(kind = CallableClassificationMapping.structuralKindFor(structuralCall), source = source)
            }
        }

        val file = element.containingFile as? XMakeFile
        val unqualifiedApi = api.findUnqualifiedApi(name, apiContext, file, element)
        return unqualifiedApi?.let {
            CallAnalysis(kind = CallableClassificationMapping.xmakeOverlayKindForApi(it), source = source)
        }
    }

    /** The call the symbol a name resolves to already answers: an inherited API by its exact
     *  runtime model, a function-valued imported module by its type. */
    private fun visibleSymbolAnswerFor(visibleSymbol: VisibleSymbol?, source: CallAnalysisSource): CallAnalysis? =
        when (visibleSymbol) {
            is VisibleSymbol.InheritedApi ->
                // table.inherit2 only merges public functions, and the inherited
                // exposure already carries the exact runtime ApiModel.
                CallAnalysis(
                    kind = CallableClassificationMapping.xmakeOverlayKindForApi(visibleSymbol.api),
                    source = source
                )

            is VisibleSymbol.ImportedModule ->
                if (visibleSymbol.inferredType is XMakeType.Function) {
                    CallAnalysis(kind = XMakeOverlayIdentifierClassification.FUNCTION_CALL, source = source)
                } else {
                    null
                }

            is VisibleSymbol.Local,
            is VisibleSymbol.BuiltinModule,
            is VisibleSymbol.BuiltinApi,
            null -> null
        }

    private fun resolveEditorRecoveryMemberCallType(
        element: LuaIdentifier,
        memberAccess: LuaIncompleteMemberAccess,
        context: ApiLookupView,
        file: XMakeFile?
    ): XMakeOverlayIdentifierClassification? {
        // Heuristic boundary: records editor recovery without promoting it to a stable semantic fact.
        val receiverType = memberAccess.receiver
            ?.let { IdentifierTypeInference.inferType(it, context) }
            ?: inferEditorRecoveryMemberReceiverType(element.project.xmakeApi, file, element, memberAccess, context)
            ?: return null

        return XMakeMemberCallResolver.resolveRecoveredMemberCall(
            element = element,
            memberAccess = memberAccess,
            receiverType = receiverType,
            context = context,
            file = file
        ).knownXMakeOverlayKind
    }

    private fun inferEditorRecoveryMemberReceiverType(
        api: XMakeProjectSemantics,
        file: XMakeFile?,
        element: LuaIdentifier,
        memberAccess: LuaIncompleteMemberAccess,
        context: ApiLookupView
    ): XMakeType? {
        resolveEditorRecoveryMemberReceiverSymbolType(element, memberAccess, context)?.let { return it }

        return when (memberAccess.separator) {
            "." -> {
                val modulePath = api.resolveVisibleModulePath(
                    modulePath = memberAccess.receiverPath,
                    context = context,
                    file = file,
                    place = element
                ) ?: return null
                XMakeType.Module(ModulePath(modulePath))
            }

            else -> null
        }
    }

    private fun resolveEditorRecoveryMemberReceiverSymbolType(
        element: LuaIdentifier,
        memberAccess: LuaIncompleteMemberAccess,
        context: ApiLookupView
    ): XMakeType? =
        MemberReceiverTypeInference.receiverSymbol(element, memberAccess.receiverPath, memberAccess.receiverEndOffset, context)
            ?.inferredType

    private fun VisibleSymbol?.shadowsDescriptionScopeCallName(): Boolean =
        when (this) {
            null, is VisibleSymbol.BuiltinApi -> false
            is VisibleSymbol.Local,
            is VisibleSymbol.ImportedModule,
            is VisibleSymbol.InheritedApi,
            is VisibleSymbol.BuiltinModule -> true
        }
}
