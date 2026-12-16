package io.xmake.lang.xmake.analysis.imports.syntax

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals

internal object ImportModulePathParser {

    fun parse(arg: PsiElement): Result<String> {
        val text = LuaStaticStringLiterals.rawText(arg)
            ?: return Result.failure(
                ModuleImportParseException("Module path must be a string literal")
            )

        if (text.length < 2) {
            return Result.failure(ModuleImportParseException("Invalid string literal"))
        }

        val unquoted = LuaStaticStringLiterals.contentText(arg) ?: text

        if (unquoted.isBlank()) {
            return Result.failure(ModuleImportParseException("Module path cannot be empty"))
        }

        return Result.success(unquoted)
    }
}
