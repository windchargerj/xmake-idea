package io.xmake.lang

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeLanguage

/** Parses a standalone snippet in the project's Lua dialect without opening an editor. */
internal fun XMakeTestCase.parseXMakeLua(source: String): XMakeFile =
    createLightFile("xmake.lua", XMakeLanguage, source) as XMakeFile

internal fun CodeInsightTestFixture.leafAtCaret(): PsiElement {
    val offset = caretOffset
    return file.findElementAt(offset)
        ?: file.findElementAt((offset - 1).coerceAtLeast(0))
        ?: error("No PSI element at caret offset $offset")
}

internal fun CodeInsightTestFixture.identifierAtCaret(): LuaIdentifier =
    requireNotNull(PsiTreeUtil.getParentOfType(leafAtCaret(), LuaIdentifier::class.java, false)) {
        "Expected identifier at caret offset $caretOffset"
    }
