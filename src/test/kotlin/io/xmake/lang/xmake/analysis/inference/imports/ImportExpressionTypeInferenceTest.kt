package io.xmake.lang.xmake.analysis.inference.imports

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

class ImportExpressionTypeInferenceTest : XMakeTestCase() {

    fun testInfersRegularImportExpressionAsModuleType() {
        code {
            """
            target("demo")
                on_load(function (target)
                    local json = import("core.base.json")
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val inferred = ImportExpressionTypeInference.infer(importCall(xmakeFile))

            assertEquals(XMakeType.Module(ModulePath("core.base.json"), hasUnknownMembers = true), inferred)
        }
    }

    fun testSkipsTryImportExpression() {
        code {
            """
            target("demo")
                on_load(function (target)
                    local json = import("core.base.json", {try = true})
                end)
            target_end()
            """.trimIndent()
        }.editor {

            assertNull(ImportExpressionTypeInference.infer(importCall(xmakeFile)))
        }
    }

    private fun importCall(file: XMakeFile): LuaFunctionCall =
        PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            .single { it.text.startsWith("import(") }
}
