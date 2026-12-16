package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier

/** The execution trace records only what a load certainly runs: branches the literal words
 *  select, conditions Lua evaluates on the way there, scope-callback globals, and functions
 *  handed to xmake as callbacks. A dynamic branch, a loop body, a script hook and a function
 *  passed as plain data all stay out. `PsiScriptExecutionBoundary` shares the same branch
 *  judgment under a wider reachability policy; its tests cover the same literals. */
class DescriptionExecutionTraceTest : XMakeTestCase() {

    fun testCallPreorderAndGlobalWriteOrderDifferForNestedCalls() {
        val root = configureXMakeLua(
            """
            local function outer(value) outer_write = value end
            local function inner() inner_write = 1 return 2 end
            outer(inner())
            local seen = outer_write
            """.trimIndent(),
        )
        val trace = requireNotNull(DescriptionFiles.executionTrace(root))
        val calls = trace.loads.single().callsInPreorder
        assertEquals(listOf("outer", "inner"), calls.map { it.calleeName })
        assertTrue(DescriptionFiles.globalDeclarationsBefore(calls.last()).isEmpty())
        val seen = identifiersNamed(root, "outer_write").last()
        assertEquals(listOf("inner_write", "outer_write"), DescriptionFiles.globalDeclarationsBefore(seen).map { it.name })
    }

    fun testARecursiveIncludeSkipsOnlyTheActiveLoadAndRepeatsSiblingEffects() {
        val child = myFixture.addFileToProject("sub/xmake.lua", "includes('..')\nshared = 1")
        val root = configureXMakeLua(
            """
            includes("sub")
            shared = 2
            includes("sub")
            local seen = shared
            """.trimIndent(),
        )
        val trace = requireNotNull(DescriptionFiles.executionTrace(root))
        assertEquals(listOf(root.virtualFile, child.virtualFile), trace.files.map { it.virtualFile })
        val (main, sub) = trace.files
        assertEquals(listOf(main, sub, main, sub, main), trace.loads.map { it.file })
        assertEquals(listOf(false, false, true, false, true), trace.loads.map { it.skippedByCycle })
        assertEquals(listOf(2, 1, 0, 1, 0), trace.loads.map { it.callsInPreorder.size })
        val seen = identifiersNamed(root, "shared").last()
        val writes = trace.globalWritesBefore(root.virtualFile, seen.textOffset)
        assertEquals(listOf(sub, main, sub), writes.map { it.file }.toList())
        assertSame(sub, DescriptionFiles.globalSourceBefore(seen, "shared"))
    }

    fun testRepeatedLoadsWithoutCallsOrWritesStillUseTheFirstEntry() {
        val sub = myFixture.addFileToProject("sub/xmake.lua", "local seen = shared")
        val root = configureXMakeLua(
            """
            shared = 1
            includes("sub")
            shared = 2
            includes("sub")
            """.trimIndent(),
        )
        val trace = requireNotNull(DescriptionFiles.executionTrace(root))
        val loads = trace.loads.filter { it.virtualFile == sub.virtualFile }
        assertEquals(2, loads.size)
        assertTrue(loads.all { !it.skippedByCycle && it.callsInPreorder.isEmpty() })
        val seen = identifiersNamed(sub, "shared").single()
        assertEquals(listOf(1, 2), loads.map { it.writeCountAt(seen.textOffset) })
        assertSame(identifiersNamed(root, "shared").first(), DescriptionFiles.globalDeclarationBefore(seen, "shared"))
    }

    fun testMultipleAssignmentPublishesOnlyTheEnvironmentTargetsAfterTheInitializer() {
        val file = configureXMakeLua(
            """
            local saved
            saved, first, second = 1, 2, first
            local result = second
            """.trimIndent(),
        )
        val initializer = identifiersNamed(file, "first").last()
        val result = identifiersNamed(file, "second").last()
        assertTrue(DescriptionFiles.globalDeclarationsBefore(initializer).isEmpty())
        assertEquals(listOf("first", "second"), DescriptionFiles.globalDeclarationsBefore(result).map { it.name })
        assertEquals(setOf("first", "second"), DescriptionFiles.of(file).single().topLevelGlobals.keys)
    }

    fun testAReplacedFunctionDoesNotRunItsOldBody() {
        myFixture.addFileToProject("replacement/xmake.lua", "helper = 42")
        val file = configureXMakeLua(
            """
            function helper() stale = 1 end
            includes("replacement")
            helper()
            local result = stale
            """.trimIndent(),
        )
        assertNull(DescriptionFiles.globalDeclarationBefore(identifiersNamed(file, "stale").last(), "stale"))
    }

    fun testAnIfTrueKeepsOnlyItsThenBranch() {
        val file = configureXMakeLua(
            """
            if true then
                target("live")
                target_end()
            else
                target("dead")
                target_end()
            end
            """.trimIndent(),
        )

        assertEquals(listOf("live"), XMakeDeclarations.shortNames(file, "target"))
    }

    fun testAnIfFalseKeepsItsElseBranch() {
        val file = configureXMakeLua(
            """
            if false then
                target("dead")
                target_end()
            else
                target("live")
                target_end()
            end
            """.trimIndent(),
        )

        assertEquals(listOf("live"), XMakeDeclarations.shortNames(file, "target"))
    }

    fun testAnIfNilKeepsItsElseBranch() {
        val file = configureXMakeLua(
            """
            if nil then
                target("dead")
                target_end()
            else
                target("live")
                target_end()
            end
            """.trimIndent(),
        )

        assertEquals(listOf("live"), XMakeDeclarations.shortNames(file, "target"))
    }

    fun testASelectedElseifBranchBeatsLaterBranches() {
        val file = configureXMakeLua(
            """
            if false then
                target("ghost")
                target_end()
            elseif true then
                target("alive")
                target_end()
            else
                target("dead")
                target_end()
            end
            """.trimIndent(),
        )

        assertEquals(listOf("alive"), XMakeDeclarations.shortNames(file, "target"))
    }

    fun testADynamicConditionKeepsNeitherBranch() {
        val file = configureXMakeLua(
            """
            local condition = dynamic()
            if condition then
                target("maybe_then")
                target_end()
            else
                target("maybe_else")
                target_end()
            end
            """.trimIndent(),
        )

        assertEquals(emptyList<String>(), XMakeDeclarations.shortNames(file, "target"))
    }

    /** A literal `true` after an undecided condition stays undecided: the `elseif` runs only
     *  when the first condition was falsy. */
    fun testALiteralTrueAfterAnUnknownConditionStaysUncertain() {
        val file = configureXMakeLua(
            """
            local condition = dynamic()
            if condition then
                target("maybe_then")
                target_end()
            elseif true then
                target("maybe_literal")
                target_end()
            end
            """.trimIndent(),
        )

        assertEquals(emptyList<String>(), XMakeDeclarations.shortNames(file, "target"))
    }

    /** The trace conservatively skips every loop body, even the first iteration of repeat. */
    fun testLoopBodiesStayOutOfTheTraceAndExecutionContinuesAfterThem() {
        val file = configureXMakeLua(
            """
            for index = 1, 2 do
                target("looped_for")
                target_end()
            end
            local remaining = 2
            while remaining > 0 do
                target("looped_while")
                target_end()
                remaining = remaining - 1
            end
            repeat
                target("looped_repeat")
                target_end()
                remaining = remaining + 1
            until remaining == 2
            target("after_loops")
            target_end()
            """.trimIndent(),
        )

        assertEquals(listOf("after_loops"), XMakeDeclarations.shortNames(file, "target"))
    }

    /** Lua evaluates an `if`'s first reachable condition on every load, so a call in it runs
     *  and contributes even though the branch itself stays undecided. */
    fun testAConditionCallRunsEvenWithoutACertainBranch() {
        val file = configureXMakeLua(
            """
            local function probe()
                target("from_condition_call")
                target_end()
                return true
            end
            if probe() then
            end
            """.trimIndent(),
        )

        assertEquals(listOf("from_condition_call"), XMakeDeclarations.shortNames(file, "target"))
    }

    /** A scope callback runs in the same interpreter during the load, so its global write
     *  reaches a file loaded after it. */
    fun testAScopeCallbackGlobalIsVisibleToALaterInclude() {
        val sub = myFixture.addFileToProject("callback-sub/xmake.lua", "local seen = helper")
        configureXMakeLua(
            """
            target("callback", function() helper = 1 end)
            includes("callback-sub")
            """.trimIndent(),
        )

        val reference = identifiersNamed(sub, "helper").single()

        assertNotNull(DescriptionFiles.globalDeclarationBefore(reference, "helper"))
    }

    /** A script hook runs later in a sandbox, so its write is not a load-time global. */
    fun testAScriptHookGlobalStaysOutOfTheTimeline() {
        val sub = myFixture.addFileToProject("hook-sub/xmake.lua", "local seen = sandbox_only")
        configureXMakeLua(
            """
            target("hooked", function()
                on_load(function() sandbox_only = 1 end)
            end)
            includes("hook-sub")
            """.trimIndent(),
        )

        val reference = identifiersNamed(sub, "sandbox_only").single()

        assertNull(DescriptionFiles.globalDeclarationBefore(reference, "sandbox_only"))
    }

    fun testAnIdentifierCallbackArgumentRunsLikeALiteral() {
        val file = configureXMakeLua(
            """
            local function common()
                target("from_common")
                target_end()
            end
            target("demo", common)
            """.trimIndent(),
        )

        assertEquals(listOf("demo", "from_common"), XMakeDeclarations.shortNames(file, "target"))
    }

    fun testOnlyTheSecondArgumentRunsAsADescriptionCallback() {
        val file = configureXMakeLua(
            """
            target("demo", function() target("from_body") end, function() target("ignored") end)
            namespace("ns", true, function() target("ignored_too") end)
            namespace_end()
            """.trimIndent(),
        )

        assertEquals(listOf("demo", "from_body"), XMakeDeclarations.shortNames(file, "target"))
    }

    /** An ordinary call receives the function as data: handing `common` over executes nothing. */
    fun testAnArgumentPassedAsDataDoesNotRun() {
        val file = configureXMakeLua(
            """
            local function common()
                target("from_common")
                target_end()
            end
            local function consume(value) return value end
            consume(common)
            """.trimIndent(),
        )

        assertEquals(emptyList<String>(), XMakeDeclarations.shortNames(file, "target"))
    }

    fun testAScriptHookArgumentStaysOutOfTheLoadTrace() {
        val file = configureXMakeLua(
            """
            local function common()
                target("from_common")
                target_end()
            end
            target("demo", function()
                on_load(common)
            end)
            """.trimIndent(),
        )

        assertEquals(listOf("demo"), XMakeDeclarations.shortNames(file, "target"))
    }

    /** A method call binds by colon: neither the same-named global function nor the method's
     *  own body becomes a certain call of the trace. */
    fun testAMethodCallRunsNoSameNamedFunction() {
        val file = configureXMakeLua(
            """
            function load()
                target("from_global_load")
                target_end()
            end
            local module = {}
            function module:load()
                target("from_method_load")
                target_end()
            end
            module:load()
            """.trimIndent(),
        )

        assertEquals(emptyList<String>(), XMakeDeclarations.shortNames(file, "target"))
    }

    private fun identifiersNamed(file: PsiFile, name: String): List<LuaIdentifier> =
        PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).filter { it.text == name }
}
