package io.xmake.lang.xmake.ide.highlighting

import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.lua.editor.highlighting.LuaSyntaxHighlighter
import io.xmake.lang.xmake.language.XMakeLanguage

class XMakeLuaSyntaxHighlighterFactory : SyntaxHighlighterFactory() {
    override fun getSyntaxHighlighter(project: Project?, virtualFile: VirtualFile?): SyntaxHighlighter {
        return LuaSyntaxHighlighter(XMakeLanguage.INSTANCE)
    }
}
