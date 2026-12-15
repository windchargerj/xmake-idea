package io.xmake.lang.xmake.ide.typing

import com.intellij.codeInsight.editorActions.QuoteHandler
import io.xmake.lang.lua.editor.typing.LuaQuoteHandler
import io.xmake.lang.xmake.language.XMakeLanguage

/** Concrete Xmake registration for the reusable Lua short-string quote handler. */
class XMakeLuaQuoteHandler : QuoteHandler by LuaQuoteHandler(XMakeLanguage.INSTANCE)
