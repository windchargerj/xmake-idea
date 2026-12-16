package io.xmake.lang.xmake.analysis.resolution.member

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.analysis.calls.LuaIncompleteMemberAccess
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.InferredValue
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.lookup.pathForReceiver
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
    val result: ApiResolutionResult,
) {
    val isVisible: Boolean get() = result is ApiResolutionResult.Resolved

    val classification: XMakeCallKind?
        get() = if (isVisible) xmakeOverlayKindFor(callKind) else null
}

internal object XMakeMemberCallResolver {

    fun resolveDirect(
        element: LuaIdentifier,
        context: ApiLookupView,
    ): XMakeMemberCallResolution? {
        val access = LuaMemberAccessDetector.findDirectMemberAccess(element) ?: return null
        val receiver = IdentifierTypeInference.inferValue(access.receiver, context) ?: return null
        return resolveMemberCall(element, receiver, access.receiver.name, access.separator, context)
    }

    fun resolveRecovered(
        element: LuaIdentifier,
        access: LuaIncompleteMemberAccess,
        context: ApiLookupView
    ): XMakeMemberCallResolution? {
        val receiver = recoveredReceiver(element, access, context) ?: return null
        return resolveMemberCall(element, receiver, access.receiverPath, access.separator, context)
    }

    private fun recoveredReceiver(
        element: LuaIdentifier,
        access: LuaIncompleteMemberAccess,
        context: ApiLookupView,
    ): InferredValue? {
        val name = access.receiverPath.substringBefore('.')
        if (name == access.receiverPath) {
            access.receiver?.let { IdentifierTypeInference.inferValue(it, context) }?.let { return it }
        }
        val symbol = MemberReceiverTypeInference.receiverSymbol(element, name, access.receiverEndOffset, context)
        if (symbol != null && (name == access.receiverPath || symbol !is VisibleSymbol.BuiltinModule)) {
            return symbol.value
        }

        if (access.separator != ".") return null
        val file = element.containingFile as? XMakeFile
        val path = element.project.xmakeAnalysis.modules.resolvePath(access.receiverPath, context, file, element)
            ?: return null
        return InferredValue(XMakeType.Module(ModulePath(path)))
    }

    fun resolveMemberCall(
        element: LuaIdentifier,
        value: InferredValue,
        receiverPath: String,
        separator: String,
        context: ApiLookupView,
    ): XMakeMemberCallResolution {
        val analysis = element.project.xmakeAnalysis
        val module = value.importedModule
        if (module != null && separator == ".") {
            val path = module.pathForReceiver(receiverPath)
            val selector = path?.let { QualifiedApiSelector.ModuleFunction(it, element.name) }
            val result = analysis.imports.resolveMember(module, receiverPath, element.name, context)
            return XMakeMemberCallResolution(MemberCallKind.MODULE_MEMBER, selector, result)
        }

        val receiver = MemberCallClassifier.classifyReceiver(value.type, separator.toMemberAccess())
        val selector = selectorFor(receiver, element.name)
        val result = selector?.let { analysis.catalog.resolveQualifiedSelector(it, context) }
            ?: ApiResolutionResult.NotFound
        return XMakeMemberCallResolution(receiver.callKind, selector, result)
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
                modules.visibleFunctions(selector.modulePath.value, context, file, place)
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
