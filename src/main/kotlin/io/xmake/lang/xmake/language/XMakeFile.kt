package io.xmake.lang.xmake.language

import com.intellij.openapi.fileTypes.FileType
import com.intellij.psi.FileViewProvider
import io.xmake.icons.XMakeIcons
import io.xmake.lang.lua.psi.LuaFile
import javax.swing.Icon

class XMakeFile(viewProvider: FileViewProvider) : LuaFile(viewProvider, XMakeLanguage) {

    override fun getFileType(): FileType {
        return XMakeFileType.INSTANCE
    }

    override fun toString(): String {
        return "XMake Lua file"
    }

    override fun getIcon(flags: Int): Icon {
        return XMakeIcons.XMAKE
    }
}
