package io.xmake.lang.xmake.analysis.description.project

/** The calls xmake loads included files for: `includes`; the two it keeps working with a
 *  deprecation warning (`core/base/interpreter.lua`, `api_builtin_add_subdirs`); and the one that
 *  hands `includes` the directory patterns of the plugins
 *  (`core/project/project.lua`, `_api_add_plugindirs`). */
internal val DESCRIPTION_INCLUDE_CALL_NAMES: Set<String> = setOf("includes", "add_subdirs", "add_subfiles", "add_plugindirs")
