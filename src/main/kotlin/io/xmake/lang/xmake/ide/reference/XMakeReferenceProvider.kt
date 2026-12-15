package io.xmake.lang.xmake.ide.reference

import io.xmake.lang.lua.editor.reference.LuaReferenceProvider

internal class XMakeReferenceProvider : LuaReferenceProvider(::XMakePsiReference)
