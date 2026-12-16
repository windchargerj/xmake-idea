package io.xmake.lang.xmake.analysis.resolution.member

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.analysis.calls.LuaIncompleteMemberAccess
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.project.ProjectModules
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.analysis.resolution.toMemberAccess
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

internal data class XMakeMemberCallResolution(
    val callKind: MemberCallKind,
    val selector: QualifiedApiSelector?,
    val isVisible: Boolean
) {
    val classification: XMakeCallKind?
        get() = if (isVisible) xmakeOverlayKindFor(callKind) else null
}

internal object XMakeMemberCallResolver {

    fun resolveDirect(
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

    fun resolveRecovered(
        element: LuaIdentifier,
        access: LuaIncompleteMemberAccess,
        context: ApiLookupView
    ): XMakeMemberCallResolution? {
        val file = element.containingFile as? XMakeFile
        val receiverType = recoveredReceiverType(element, access, context, file) ?: return null
        return resolveMemberCall(element, receiverType, access.separator, context, file)
    }

    private fun recoveredReceiverType(
        element: LuaIdentifier,
        access: LuaIncompleteMemberAccess,
        context: ApiLookupView,
        file: XMakeFile?
    ): XMakeType? {
        access.receiver?.let { IdentifierTypeInference.inferType(it, context) }?.let { return it }

        val symbol = MemberReceiverTypeInference.receiverSymbol(
            element, access.receiverPath, access.receiverEndOffset, context
        )
        symbol?.inferredType?.let { return it }

        if (access.separator != ".") return null
        val path = element.project.xmakeAnalysis.modules.resolvePath(access.receiverPath, context, file, element) ?: return null
        return XMakeType.Module(ModulePath(path))
    }

    private fun resolveMemberCall(
        element: LuaIdentifier,
        receiverType: XMakeType,
        separator: String,
        context: ApiLookupView,
        file: XMakeFile?
    ): XMakeMemberCallResolution {
        val memberAccess = separator.toMemberAccess()
        val receiver = MemberCallClassifier.classifyReceiver(receiverType, memberAccess)
        val selector = selectorFor(receiver, element.name)
        val analysis = element.project.xmakeAnalysis
        val isVisible = selector != null &&
            isMemberVisible(analysis.catalog, analysis.modules, selector, context, file, element)
        return XMakeMemberCallResolution(
            callKind = receiver.callKind,
            selector = selector,
            isVisible = isVisible
        )
    }

    fun isMemberVisible(
        catalog: ProjectApiCatalog,
        modules: ProjectModules,
        selector: QualifiedApiSelector,
        context: ApiLookupView,
        file: XMakeFile? = null,
        place: PsiElement? = null
    ): Boolean =
        when (selector) {
            is QualifiedApiSelector.ModuleFunction ->
                modules.receiverFunctions(selector.modulePath.value, context, file, place)
                    .any { it.name == selector.functionName }

            is QualifiedApiSelector.InstanceMethod ->
                catalog.instanceApis(selector.instanceType, context).any { it.name == selector.methodName }
        }

    private fun selectorFor(
        receiver: MemberReceiver,
        memberName: String
    ): QualifiedApiSelector? =
        when (receiver) {
            is MemberReceiver.Module ->
                QualifiedApiSelector.ModuleFunction(
                    modulePath = receiver.path,
                    functionName = memberName
                )

            is MemberReceiver.Instance ->
                QualifiedApiSelector.InstanceMethod(
                    instanceType = receiver.type,
                    methodName = memberName
                )

            MemberReceiver.Incompatible, MemberReceiver.Unknown -> null
        }
}

private fun xmakeOverlayKindFor(callKind: MemberCallKind): XMakeCallKind? =
    when (callKind) {
        MemberCallKind.MODULE_MEMBER -> XMakeCallKind.MODULE_CALL
        MemberCallKind.INSTANCE_METHOD -> XMakeCallKind.INSTANCE_METHOD
        MemberCallKind.UNKNOWN -> null
    }
