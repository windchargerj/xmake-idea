package io.xmake.lang.xmake.analysis.calls

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionCall

class XMakeGlobalCallNamesTest : XMakeTestCase() {

    fun testAcceptsExactCallerSuppliedImportAndAddImportsNames() {
        listOf("import", "inherit", "add_imports").forEach { name ->
            val call = callNamed("$name(\"core.base.json\")", name)

            assertTrue(call.isDirectGlobalCall(setOf(name)))
            assertFalse(call.isDirectGlobalCall(setOf("other")))
        }
    }

    fun testRejectsDotColonAndChainedCalls() {
        listOf(
            "module.import(\"core.base.json\")",
            "module:import(\"core.base.json\")",
        ).forEach { code ->
            val call = singleCall(code)
            assertFalse(call.isDirectGlobalCall(setOf("import")))
        }

        val file = configureXMakeLua("import(\"core.base.json\")(true)")
        val outerCall = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            .maxBy { it.textLength }
        assertFalse(outerCall.isDirectGlobalCall(setOf("import")))
    }

    fun testRejectsVisibleLocalFunctionAndValueShadows() {
        val functionShadow = callNamed(
            """
            local function import()
            end
            import("core.base.json")
            """.trimIndent(),
            "import",
        )
        assertFalse(
            functionShadow.isDirectGlobalCall(setOf("import")),
        )

        val valueShadow = callNamed(
            """
            local add_imports = function()
            end
            add_imports("core.base.json")
            """.trimIndent(),
            "add_imports",
        )
        assertFalse(
            valueShadow.isDirectGlobalCall(setOf("add_imports")),
        )
    }

    fun testDoesNotBranchOnDescriptionOrScriptDomain() {
        val descriptionCall = callNamed("add_imports(\"core.base.json\")", "add_imports")
        assertTrue(
            descriptionCall.isDirectGlobalCall(setOf("add_imports")),
        )

        val scriptCall = callNamed(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                end)
            target_end()
            """.trimIndent(),
            "import",
        )
        assertTrue(scriptCall.isDirectGlobalCall(setOf("import")))
    }

    private fun callNamed(code: String, name: String): LuaFunctionCall {
        val file = configureXMakeLua(code)
        return requireNotNull(
            PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
                .singleOrNull { it.calleeName == name },
        )
    }

    private fun singleCall(code: String): LuaFunctionCall {
        val file = configureXMakeLua(code)
        return PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single()
    }
}
