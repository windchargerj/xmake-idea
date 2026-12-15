package io.xmake.lang.lua.psi

import com.intellij.extapi.psi.PsiFileBase
import com.intellij.lang.Language
import com.intellij.psi.FileViewProvider

abstract class LuaFile(
    viewProvider: FileViewProvider,
    language: Language
) : PsiFileBase(viewProvider, language)
