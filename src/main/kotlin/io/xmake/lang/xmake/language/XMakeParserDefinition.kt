package io.xmake.lang.xmake.language

import io.xmake.lang.lua.parser.LuaParserDefinition

class XMakeParserDefinition : LuaParserDefinition(
    language = XMakeLanguage,
    elementTypes = XMakeLanguage.elementTypes,
    fileFactory = ::XMakeFile,
    syntaxOf = { it.luaDialect.syntax() },
)
