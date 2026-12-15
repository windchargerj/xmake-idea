package io.xmake.lang.xmake.ide.settings

import com.intellij.application.options.TabbedLanguageCodeStylePanel
import com.intellij.openapi.editor.colors.EditorColorsScheme
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter
import com.intellij.openapi.editor.highlighter.EditorHighlighter
import com.intellij.openapi.fileTypes.FileType
import com.intellij.psi.codeStyle.CodeStyleSettings
import io.xmake.lang.lua.editor.highlighting.LuaSyntaxHighlighter
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.lang.xmake.language.XMakeLanguage

class XMakeCodeStylePanel(
    currentSettings: CodeStyleSettings,
    settings: CodeStyleSettings
) : TabbedLanguageCodeStylePanel(XMakeLanguage.INSTANCE, currentSettings, settings) {

    override fun initTabs(settings: CodeStyleSettings) {
        addIndentOptionsTab(settings)
        addSpacesTab(settings)
        addBlankLinesTab(settings)
    }

    override fun createHighlighter(scheme: EditorColorsScheme): EditorHighlighter =
        LexerEditorHighlighter(LuaSyntaxHighlighter(XMakeLanguage.INSTANCE), scheme)

    override fun getFileType(): FileType = XMakeFileType.INSTANCE
}
