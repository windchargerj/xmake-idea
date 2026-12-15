package io.xmake.lang.xmake.script.modules

enum class ImportedObjectKind {
    MODULE,
    DIRECTORY,
    NATIVE_BINARY,
    NATIVE_SHARED,
    CALLABLE
}

val ImportedObjectKind.isModuleLike: Boolean
    get() = this != ImportedObjectKind.CALLABLE
