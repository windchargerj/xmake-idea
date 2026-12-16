package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.RuntimeExceptionWithAttachments
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase

class PsiScriptImportDeclarationCollectorTest : XMakeTestCase() {

    fun testCollectsTypedScriptDeclarationsInEncounterOrder() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local json = import("core.base.json")
                    import("")
                    inherit("core.base.option")
                end)
            target_end()
            """.trimIndent()
        )

        val result = read { PsiScriptImportDeclarationCollector.collect(file) }

        assertEquals(listOf("core.base.json", "core.base.option"), result.map { it.modulePath.value })
        assertEquals("json", result.first().assignmentName)
        assertTrue(result.last().spec.inheritsApis)
        assertTrue(read { result.all { declaration -> declaration.importCall?.isValid == true } })
    }

    /** A function body contributes imports only when reachable code calls it: an unexecuted
     *  definition cannot bind a name into the script. */
    fun testCollectsCalledFunctionImportsButLeavesUncalledBodiesOut() {
        val file = configureXMakeLua(
            """
            local function called()
                import("core.base.called")
                local function nestedCalled()
                    import("core.base.nested")
                end
                local function nestedHidden()
                    import("core.base.hidden")
                end
                nestedCalled()
            end
            local function uncalled()
                import("core.base.uncalled")
            end
            called()
            """.trimIndent()
        )

        val result = read { PsiScriptImportDeclarationCollector.collect(file) }

        assertEquals(
            listOf("core.base.called", "core.base.nested"),
            result.map { it.modulePath.value },
        )
    }

    /** A literal `false` branch never runs, so its import is not a definite binding. */
    fun testSkipsImportsInALiteralFalseBranch() {
        val file = configureXMakeLua("if false then import(\"core.base.dead\") end")

        val result = read { PsiScriptImportDeclarationCollector.collect(file) }

        assertEquals(emptyList<String>(), result.map { it.modulePath.value })
    }

    fun testRequiresCallerOwnedReadAccess() {
        val file = configureXMakeLua("import(\"core.base.json\")")

        val failure = runCatching {
            AppExecutorUtil.getAppExecutorService().submit {
                PsiScriptImportDeclarationCollector.collect(file)
            }.get()
        }.exceptionOrNull()?.let { error -> error.cause ?: error }

        assertNotNull("expected a read-access assertion", failure)
        assertTrue(
            "expected a platform read-access failure, got ${failure?.javaClass?.name}",
            failure is RuntimeExceptionWithAttachments || failure is AssertionError || failure is IllegalStateException,
        )
    }

    /** A literal `true` branch runs and its `else` does not; the shared literal-branch rule
     *  decides for this boundary the way it does for the description trace. */
    fun testCollectsImportsOfASelectivelyTrueBranchOnly() {
        val file = configureXMakeLua(
            """
            if true then
                import("core.base.live_then")
            else
                import("core.base.dead_else_of_true")
            end
            """.trimIndent()
        )

        val result = read { PsiScriptImportDeclarationCollector.collect(file) }

        assertEquals(listOf("core.base.live_then"), result.map { it.modulePath.value })
    }

    /** The `else` after only literal-false conditions is what runs. */
    fun testCollectsImportsOfTheElseBranchAfterLiteralFalse() {
        val file = configureXMakeLua(
            """
            if false then
                import("core.base.dead_then")
            else
                import("core.base.live_else")
            end
            """.trimIndent()
        )

        val result = read { PsiScriptImportDeclarationCollector.collect(file) }

        assertEquals(listOf("core.base.live_else"), result.map { it.modulePath.value })
    }

    /** An undecided condition keeps both branches: reachability is wider than certainty, so
     *  this boundary keeps what the certain description trace leaves out. */
    fun testKeepsImportsOnBothSidesOfADynamicCondition() {
        val file = configureXMakeLua(
            """
            local condition = enabled()
            if condition then
                import("core.base.maybe_then")
            else
                import("core.base.maybe_else")
            end
            """.trimIndent()
        )

        val result = read { PsiScriptImportDeclarationCollector.collect(file) }

        assertEquals(
            listOf("core.base.maybe_then", "core.base.maybe_else"),
            result.map { it.modulePath.value },
        )
    }

    /** A loop body can run, so its imports stay reachable here. */
    fun testKeepsImportsInsideLoopsReachable() {
        val file = configureXMakeLua(
            """
            for index = 1, 2 do
                import("core.base.in_for")
            end
            while stop do
                import("core.base.in_while")
            end
            """.trimIndent()
        )

        val result = read { PsiScriptImportDeclarationCollector.collect(file) }

        assertEquals(listOf("core.base.in_for", "core.base.in_while"), result.map { it.modulePath.value })
    }

    /** A method call binds by colon, never by an environment name: `module:load()` must not
     *  reach a same-file `function load()` and collect its imports. */
    fun testAMethodCallDoesNotReachASameNamedGlobalFunction() {
        val file = configureXMakeLua(
            """
            function load()
                import("core.base.from_global_load")
            end
            local module = {}
            function module:load()
                import("core.base.from_method")
            end
            module:load()
            """.trimIndent()
        )

        val result = read { PsiScriptImportDeclarationCollector.collect(file) }

        assertEquals(emptyList<String>(), result.map { it.modulePath.value })
    }
    private fun <T> read(action: () -> T): T =
        ReadAction.computeBlocking<T, RuntimeException>(action)
}
