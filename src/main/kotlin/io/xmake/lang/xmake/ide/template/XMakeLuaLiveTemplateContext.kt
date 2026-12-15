package io.xmake.lang.xmake.ide.template

import com.intellij.codeInsight.template.TemplateActionContext
import com.intellij.codeInsight.template.TemplateContextType
import io.xmake.lang.lua.editor.template.LuaLiveTemplateContext
import io.xmake.lang.xmake.language.XMakeLanguage

/** Concrete Xmake registration for the reusable Lua live-template context. */
class XMakeLuaLiveTemplateContext : TemplateContextType("XMake Lua") {

    private val delegate = LuaLiveTemplateContext(XMakeLanguage.INSTANCE)

    override fun isInContext(context: TemplateActionContext): Boolean =
        delegate.isInContext(context)
}
