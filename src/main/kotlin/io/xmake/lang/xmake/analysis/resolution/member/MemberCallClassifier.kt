package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

/** What a receiver type and its `.`/`:` separator resolve to: a module path, an instance type,
 *  a separator its receiver type contradicts, or a receiver/separator the classifier does not know. */
internal sealed interface MemberReceiver {
    data class Module(val path: ModulePath) : MemberReceiver
    data class Instance(val type: InstanceType) : MemberReceiver
    data object Incompatible : MemberReceiver
    data object Unknown : MemberReceiver
}

internal val MemberReceiver.callKind: MemberCallKind
    get() = when (this) {
        is MemberReceiver.Module -> MemberCallKind.MODULE_MEMBER
        is MemberReceiver.Instance -> MemberCallKind.INSTANCE_METHOD
        MemberReceiver.Incompatible, MemberReceiver.Unknown -> MemberCallKind.UNKNOWN
    }

object MemberCallClassifier {

    internal fun classifyReceiver(receiverType: XMakeType, memberAccess: MemberAccess): MemberReceiver =
        when (receiverType) {
            is XMakeType.Module -> when (memberAccess) {
                MemberAccess.DOT -> MemberReceiver.Module(receiverType.path)
                MemberAccess.COLON -> MemberReceiver.Incompatible
                MemberAccess.UNKNOWN -> MemberReceiver.Unknown
            }

            is XMakeType.Instance -> when (memberAccess) {
                MemberAccess.COLON -> MemberReceiver.Instance(receiverType.instanceType)
                MemberAccess.DOT -> MemberReceiver.Incompatible
                MemberAccess.UNKNOWN -> MemberReceiver.Unknown
            }

            XMakeType.Function, XMakeType.Unknown -> MemberReceiver.Unknown
        }

    fun classify(receiverType: XMakeType, memberAccess: MemberAccess): MemberCallKind =
        classifyReceiver(receiverType, memberAccess).callKind
}
