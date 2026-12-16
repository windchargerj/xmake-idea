package io.xmake.lang.xmake.analysis.script.imports

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.language.XMakeFile

class PsiScriptExecutionBoundaryTest : XMakeTestCase() {
    fun testAFunctionDeclaredAfterACallDoesNotReachThatCall() {
        val file = configureXMakeLua(
            """
            helper()
            function helper()
                import("helper.module")
            end
            """.trimIndent()
        )

        assertEquals(emptyList<String>(), reachableImports(file))
    }

    fun testAFunctionDeclaredInADeadBranchDoesNotReachALaterCall() {
        val file = configureXMakeLua(
            """
            if false then
                function helper()
                    import("helper.module")
                end
            end
            helper()
            """.trimIndent()
        )

        assertEquals(emptyList<String>(), reachableImports(file))
    }

    fun testAReachableFunctionDeclaredBeforeItsCallReachesItsImports() {
        val file = configureXMakeLua(
            """
            function helper()
                import("helper.module")
            end
            helper()
            """.trimIndent()
        )

        assertEquals(listOf("helper.module"), reachableImports(file))
    }

    fun testADirectFunctionArgumentAtTheTopLevelIsRetainedAsACallbackCandidate() {
        val file = configureXMakeLua(
            """
            target("demo", function()
                import("callback.module")
            end)
            """.trimIndent()
        )

        assertEquals(listOf("callback.module"), reachableImports(file))
    }

    fun testRecursiveCallsCollectEachReachableImportOnce() {
        val file = configureXMakeLua(
            """
            local function helper()
                import("helper.module")
                helper()
            end
            helper()
            helper()
            import("main.module")
            """.trimIndent()
        )

        assertEquals(listOf("helper.module", "main.module"), reachableImports(file))
    }

    private fun reachableImports(file: XMakeFile): List<String> =
        PsiScriptExecutionBoundary.reachableCalls(file)
            .filter { it.calleeName == "import" }
            .map { requireNotNull(LuaCallArgumentShapes.firstStaticStringArgument(it)) }
}
