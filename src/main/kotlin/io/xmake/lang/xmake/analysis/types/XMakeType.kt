package io.xmake.lang.xmake.analysis.types

import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

sealed interface XMakeType {

    data class Module(
        val path: ModulePath,
        /** Imported modules may expose additional members, so unresolved members are not diagnostics. */
        val hasUnknownMembers: Boolean = false
    ) : XMakeType

    data class Instance(
        val instanceType: InstanceType
    ) : XMakeType

    data object Function : XMakeType

    data object Unknown : XMakeType
}
