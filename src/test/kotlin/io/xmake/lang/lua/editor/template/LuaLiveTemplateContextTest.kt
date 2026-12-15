package io.xmake.lang.lua.editor.template

import com.intellij.codeInsight.template.TemplateActionContext
import com.intellij.lang.Language
import com.intellij.psi.PsiFile
import com.intellij.testFramework.LightVirtualFile
import io.xmake.lang.xmake.language.XMakeLanguage
import java.lang.reflect.Proxy
import junit.framework.TestCase

class LuaLiveTemplateContextTest : TestCase() {

    fun testMatchesConfiguredAndDerivedLanguagesOnly() {
        val configured = ConfiguredLanguage
        val derived = DerivedLanguage
        val unrelated = UnrelatedLanguage
        val context = LuaLiveTemplateContext(configured)

        assertTrue(context.isInContext(actionContext(fileFor(configured))))
        assertTrue(context.isInContext(actionContext(fileFor(derived))))
        assertFalse(context.isInContext(actionContext(fileFor(unrelated))))
    }

    private fun fileFor(language: Language): PsiFile =
        Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(PsiFile::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getLanguage" -> language
                "getVirtualFile" -> LightVirtualFile("template.lua", XMakeLanguage.INSTANCE, "")
                "isValid" -> true
                else -> defaultValue(method.returnType)
            }
        } as PsiFile

    private fun actionContext(file: PsiFile): TemplateActionContext =
        TemplateActionContext.expanding(file, 0)

    private fun defaultValue(type: Class<*>): Any? = when (type) {
        Boolean::class.javaPrimitiveType -> false
        Byte::class.javaPrimitiveType -> 0.toByte()
        Short::class.javaPrimitiveType -> 0.toShort()
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Float::class.javaPrimitiveType -> 0f
        Double::class.javaPrimitiveType -> 0.0
        Char::class.javaPrimitiveType -> '\u0000'
        else -> null
    }

    private object ConfiguredLanguage : Language("LUA_TEMPLATE_TEST")

    private object DerivedLanguage : Language(ConfiguredLanguage, "LUA_TEMPLATE_DERIVED_TEST")

    private object UnrelatedLanguage : Language("LUA_TEMPLATE_UNRELATED_TEST")
}
