package io.xmake.lang.xmake.ide.typing

import com.intellij.lang.PairedBraceMatcher
import io.xmake.lang.lua.editor.typing.LuaBraceMatcher
import io.xmake.lang.xmake.language.XMakeLanguage

/** Concrete Xmake registration for the reusable Lua brace matcher. */
class XMakeLuaBraceMatcher : PairedBraceMatcher by LuaBraceMatcher(XMakeLanguage.INSTANCE)
