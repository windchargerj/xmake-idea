package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals

/** A reference on what a static Lua string names. */
internal abstract class XMakeStringPsiReference(
    protected val referenceElement: PsiElement,
    protected val string: LuaString,
) : PsiReference {

    final override fun getElement(): PsiElement = referenceElement

    final override fun getRangeInElement(): TextRange =
        requireNotNull(LuaStaticStringLiterals.exactUnescapedStaticContentRange(string)) {
            "A reference on a string requires static unescaped string content: ${string.text}"
        }

    final override fun getCanonicalText(): String =
        requireNotNull(LuaStaticStringLiterals.exactUnescapedStaticContentText(string))

    final override fun isSoft(): Boolean = true
}
