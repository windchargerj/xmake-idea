package io.xmake.lang

import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeLanguage

/** Parses a standalone snippet in the project's Lua dialect without opening an editor. */
internal fun XMakeTestCase.parseXMakeLua(source: String): XMakeFile =
    createLightFile("xmake.lua", XMakeLanguage, source) as XMakeFile
