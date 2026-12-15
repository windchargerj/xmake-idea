package io.xmake.lang.xmake.ide.formatting

import com.intellij.formatting.FormattingContext
import com.intellij.formatting.FormattingModel
import com.intellij.formatting.FormattingModelBuilder
import io.xmake.lang.lua.editor.formatting.LuaFormattingModelBuilder
import io.xmake.lang.xmake.language.XMakeLanguage

/** Concrete Xmake registration for the reusable Lua formatting implementation. */
class XMakeFormattingModelBuilder : FormattingModelBuilder {
    private val delegate = LuaFormattingModelBuilder(
        XMakeLanguage.INSTANCE,
        ::XMakeLuaBlockIndentation
    )

    override fun createModel(formattingContext: FormattingContext): FormattingModel =
        delegate.createModel(formattingContext)
}
