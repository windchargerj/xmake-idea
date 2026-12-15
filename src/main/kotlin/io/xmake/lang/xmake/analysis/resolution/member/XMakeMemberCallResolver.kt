package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.lua.analysis.calls.LuaIncompleteMemberAccess
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.analysis.resolution.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.resolution.toMemberAccess
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile

internal data class XMakeMemberCallResolution(
    val receiverType: XMakeType,
    val memberAccess: MemberAccess,
    val callKind: MemberCallKind,
    val selector: QualifiedApiSelector?,
    val isKnown: Boolean
) {
    val knownXMakeOverlayKind: XMakeOverlayIdentifierClassification?
        get() = if (isKnown) xmakeOverlayKindFor(callKind) else null
}

internal object XMakeMemberCallResolver {

    fun resolveDirectMemberCall(
        element: LuaIdentifier,
        context: ApiLookupView,
        file: XMakeFile? = element.containingFile as? XMakeFile
    ): XMakeMemberCallResolution? {
        val memberAccess = LuaMemberAccessDetector.findDirectMemberAccess(element) ?: return null
        val receiverType = IdentifierTypeInference.inferType(memberAccess.receiver, context) ?: return null
        return resolveMemberCall(
            element = element,
            receiverType = receiverType,
            separator = memberAccess.separator,
            context = context,
            file = file
        )
    }

    fun resolveRecoveredMemberCall(
        element: LuaIdentifier,
        memberAccess: LuaIncompleteMemberAccess,
        receiverType: XMakeType,
        context: ApiLookupView,
        file: XMakeFile? = element.containingFile as? XMakeFile
    ): XMakeMemberCallResolution =
        resolveMemberCall(
            element = element,
            receiverType = receiverType,
            separator = memberAccess.separator,
            context = context,
            file = file
        )

    private fun resolveMemberCall(
        element: LuaIdentifier,
        receiverType: XMakeType,
        separator: String,
        context: ApiLookupView,
        file: XMakeFile?
    ): XMakeMemberCallResolution {
        val memberAccess = separator.toMemberAccess()
        val callKind = MemberCallClassifier.classify(receiverType, memberAccess)
        val selector = selectorFor(receiverType, element.name, callKind)
        val isKnown = selector != null &&
            XMakeCallKnownnessRules.isQualifiedCallKnown(element.project.xmakeApi, selector, context, file)
        return XMakeMemberCallResolution(
            receiverType = receiverType,
            memberAccess = memberAccess,
            callKind = callKind,
            selector = selector,
            isKnown = isKnown
        )
    }

    private fun selectorFor(
        receiverType: XMakeType,
        memberName: String,
        callKind: MemberCallKind
    ): QualifiedApiSelector? =
        when (callKind) {
            MemberCallKind.MODULE_MEMBER ->
                QualifiedApiSelector.ModuleFunction(
                    modulePath = (receiverType as XMakeType.Module).path,
                    functionName = memberName
                )

            MemberCallKind.INSTANCE_METHOD ->
                QualifiedApiSelector.InstanceMethod(
                    instanceType = (receiverType as XMakeType.Instance).instanceType,
                    methodName = memberName
                )

            MemberCallKind.UNKNOWN -> null
        }

}

private fun xmakeOverlayKindFor(callKind: MemberCallKind): XMakeOverlayIdentifierClassification? =
    when (callKind) {
        MemberCallKind.MODULE_MEMBER -> XMakeOverlayIdentifierClassification.MODULE_CALL
        MemberCallKind.INSTANCE_METHOD -> XMakeOverlayIdentifierClassification.INSTANCE_METHOD
        MemberCallKind.UNKNOWN -> null
    }
