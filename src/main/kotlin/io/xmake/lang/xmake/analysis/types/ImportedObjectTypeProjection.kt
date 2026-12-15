package io.xmake.lang.xmake.analysis.types

import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

internal fun ImportedObjectKind.toXMakeType(modulePath: ModulePath): XMakeType =
    when (this) {
        ImportedObjectKind.MODULE -> XMakeType.Module(modulePath, hasUnknownMembers = true)
        ImportedObjectKind.CALLABLE -> XMakeType.Function
        ImportedObjectKind.DIRECTORY,
        ImportedObjectKind.NATIVE_BINARY,
        ImportedObjectKind.NATIVE_SHARED -> XMakeType.Unknown
    }
