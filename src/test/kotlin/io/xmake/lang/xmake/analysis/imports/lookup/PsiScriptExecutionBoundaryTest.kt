package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.language.XMakeFile

class PsiScriptExecutionBoundaryTest : XMakeTestCase() {
    fun testAParallelWriteTakesEffectOnlyAfterTheLastInitializer() {
        val file = configureXMakeLua(
            """
            local f, g = function() import("before") end, function() import("unused") end
            g, f, result = function() import("other") end, function() import("unused.new") end, f()
            g()
            """.trimIndent()
        )
        assertEquals(listOf("before", "other"), reachableImports(file))
    }

    fun testOnlyTheLastVisibleWriteSuppliesTheCalledBody() {
        val file = configureXMakeLua(
            """
            function run() import("old") end
            run = function() import("replacement") end
            run()
            local run = function() import("local") end
            run = nil
            run()
            function stopped() import("stopped") end
            stopped = false
            stopped()
            """.trimIndent()
        )
        assertEquals(listOf("replacement"), reachableImports(file))
    }

    fun testCallbacksBelongToTheirDirectArgumentGroupIncludingParenthesizedValues() {
        val file = configureXMakeLua(
            """
            hook((function() import("grouped") end))((function() import("second") end))
            hook({ callback = function() import("field") end })
            hook(function() import("operand") end and replacement)
            """.trimIndent()
        )
        assertEquals(listOf("grouped", "second"), reachableImports(file))
    }

    fun testRepeatedCallsSeeTheHelpersAvailableAtEachInvocation() {
        val file = configureXMakeLua(
            """
            local function run() helper() end
            function helper() import("first") end
            run()
            function helper() import("skipped") end
            function helper() import("last") end
            run()
            """.trimIndent()
        )
        assertEquals(listOf("first", "last"), reachableImports(file))
    }

    fun testPossibleReplacementKeepsBothBodiesAndADeadWriteCannotMaskThem() {
        val file = configureXMakeLua(
            """
            local helper = function() import("initial") end
            if enabled then helper = function() import("possible") end end
            if false then helper = nil end
            helper()
            """.trimIndent()
        )
        assertEquals(listOf("initial", "possible"), reachableImports(file))
    }

    fun testOnlyBindingsOutsideTheLoopCanKeepAFunctionFromAnEarlierIteration() {
        val file = configureXMakeLua(
            """
            local outer = function() import("initial") end
            while running do
                local inner = function() import("fresh") end
                outer()
                inner()
                outer = function() import("previous") end
                inner = function() import("discarded") end
            end
            """.trimIndent()
        )
        assertEquals(listOf("initial", "fresh", "previous"), reachableImports(file))
    }

    fun testOnlyStaticDottedReceiversReachTheMatchingFunction() {
        val file = configureXMakeLua(
            """
            function api.nested.load() import("direct") end
            function api.load() import("unrelated") end
            api -- receiver
                .nested.load()
            api[index].load()
            api:load()
            """.trimIndent()
        )
        assertEquals(listOf("direct"), reachableImports(file))
    }

    fun testDottedCallUsesItsOwnReceiverAndFunctionSlot() {
        val file = configureXMakeLua(
            """
            local api = {}
            local unused
            unused, api.run = function() import("unused") end, function() import("member") end
            do
                local api = {}
                function api.run() import("shadow") end
            end
            api.run()
            """.trimIndent()
        )
        assertEquals(listOf("member"), reachableImports(file))
    }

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
