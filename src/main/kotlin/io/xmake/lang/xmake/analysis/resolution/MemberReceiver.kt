package io.xmake.lang.xmake.analysis.resolution

import io.xmake.lang.xmake.analysis.lookup.InferredValue
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.lang.xmake.script.modules.isModuleLike

/** The receiver of a call or a completion, before a member name is looked up. */
internal sealed interface MemberReceiver {
    data class Module(val path: ModulePath, val value: InferredValue) : MemberReceiver {
        val exactBinding get() = value.importedModule?.takeIf { it.modulePath == path }
        val hasUnknownMembers get() = (value.type as? XMakeType.Module)?.hasUnknownMembers == true
    }

    data class Instance(val type: InstanceType) : MemberReceiver
    data class Incompatible(val value: InferredValue) : MemberReceiver
    data object Unknown : MemberReceiver
}

/** A dotted builtin needs lookup by its full name. An untyped local still shadows that name. */
internal fun VisibleSymbol.receiverValue(receiverPath: String): InferredValue? {
    if (this is VisibleSymbol.BuiltinModule && '.' in receiverPath) return null
    return value ?: InferredValue(XMakeType.Unknown)
}

/** Only the first segment of the written path names the inferred value. */
internal fun InferredValue.memberReceiver(receiverPath: String, access: MemberAccess): MemberReceiver {
    if (access == MemberAccess.UNKNOWN) return MemberReceiver.Unknown
    val instance = type as? XMakeType.Instance
    if (instance != null) {
        return if (access == MemberAccess.COLON && '.' !in receiverPath) MemberReceiver.Instance(instance.instanceType)
        else MemberReceiver.Incompatible(this)
    }

    // Directory and native imports can carry exports even when their Lua type is unknown.
    val root = importedModule?.takeIf { it.kind.isModuleLike }?.modulePath
        ?: (type as? XMakeType.Module)?.path
        ?: return MemberReceiver.Unknown
    if (access != MemberAccess.DOT) return MemberReceiver.Incompatible(this)
    val suffix = receiverPath.substringAfter('.', "")
    // A project file shadows the entire catalog namespace of the same name.
    if (suffix.isNotEmpty() && importedModule?.isLocal == true) return MemberReceiver.Incompatible(this)
    val path = if (suffix.isEmpty()) root else ModulePath("$root.$suffix")
    return MemberReceiver.Module(path, this)
}
