package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.vfs.VirtualFile

// IntelliJ-backed module file search/provenance; not a pure Xmake module model.
enum class ModuleFileSource {
    LOCAL,
    XMAKE
}

enum class ModuleFileKind {
    LUA_FILE,
    LUA_DIRECTORY,
    NATIVE_BINARY,
    NATIVE_SHARED
}

enum class ModuleSearchRootSource {
    SCRIPT_DIRECTORY,
    ROOTDIR_ABSOLUTE,
    ROOTDIR_RELATIVE_VIRTUAL,
    ROOTDIR_RELATIVE_LOCAL_PATH,
    XMAKE_ENV_MODULES,
    XMAKE_GLOBAL_MODULES,
    XMAKE_MODULES,
    XMAKE_CORE_IMPORT_MODULES,
    MODULE_DIRECTORY
}

data class ResolvedModuleFile(
    val file: VirtualFile,
    val kind: ModuleFileKind,
    val source: ModuleFileSource,
    val searchRootSource: ModuleSearchRootSource
)
