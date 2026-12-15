package io.xmake.lang.lua.editor.template

import com.intellij.codeInsight.template.TemplateActionContext
import com.intellij.codeInsight.template.TemplateContextType
import com.intellij.lang.Language

class LuaLiveTemplateContext(private val language: Language) : TemplateContextType("XMake Lua") {

    override fun isInContext(context: TemplateActionContext): Boolean =
        context.file.language.isKindOf(language)
}
