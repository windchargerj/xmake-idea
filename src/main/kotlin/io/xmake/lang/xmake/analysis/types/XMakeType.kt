package io.xmake.lang.xmake.analysis.types

import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

sealed interface XMakeType {

    data class Module(
        val path: ModulePath,
        /** True when the members the IDE can list may be fewer than the module exposes, so that a
         *  member it cannot resolve is not reported. A module bound by an `import` has such a list; a
         *  builtin module reached by name has not, the catalog listing every public function of it. */
        val hasUnknownMembers: Boolean = false
    ) : XMakeType

    data class Instance(
        val instanceType: InstanceType
    ) : XMakeType

    data object Function : XMakeType

    data object Unknown : XMakeType
}
