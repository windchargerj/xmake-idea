package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier

/** Only writes and includes guaranteed to execute enter the shared description. */
class DescriptionExecutionTraceTest : XMakeTestCase() {

    fun testNestedCallWritesBecomeVisibleBeforeTheOuterFunctionsWrites() {
        val root = configureXMakeLua(
            """
            local function outer(value) outer_write = value end
            local function inner() inner_write = 1 return 2 end
            outer(inner())
            local seen = outer_write
            """.trimIndent(),
        )
        val innerCall = identifiersNamed(root, "inner").last()
        assertTrue(DescriptionGlobals.declarationsBefore(innerCall).isEmpty())
        val seen = identifiersNamed(root, "outer_write").last()
        assertEquals(listOf("inner_write", "outer_write"), DescriptionGlobals.declarationsBefore(seen).map { it.name })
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
        val childWrite = identifiersNamed(child, "shared").single()
        val (rootWrite, seen) = identifiersNamed(root, "shared")
        assertNull(DescriptionGlobals.declarationBefore(childWrite, "shared"))
        assertSame(childWrite, DescriptionGlobals.declarationBefore(rootWrite, "shared"))
        assertEquals(
            listOf(childWrite, rootWrite, childWrite),
            DescriptionGlobals.writesBefore(seen, seen.textOffset).toList(),
        )
        assertEquals(child.virtualFile, DescriptionGlobals.sourceBefore(seen, "shared")?.virtualFile)
        assertSame(childWrite, DescriptionGlobals.declarationBefore(seen, "shared"))
    }

    fun testRepeatedLoadsWithoutCallsOrWritesStillUseTheFirstEntry() {
        val sub = myFixture.addFileToProject("sub/xmake.lua", "local seen = shared")
        val root = configureXMakeLua(
            """
            shared = 1
            includes("sub")
            shared = 2
            includes("sub")
            local after = shared
            """.trimIndent(),
        )
        val (first, second, after) = identifiersNamed(root, "shared")
        val seen = identifiersNamed(sub, "shared").single()
        assertSame(first, DescriptionGlobals.declarationBefore(seen, "shared"))
        assertEquals(listOf(first), DescriptionGlobals.writesBefore(seen, seen.textOffset).toList())
        assertSame(second, DescriptionGlobals.declarationBefore(after, "shared"))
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
        assertTrue(DescriptionGlobals.declarationsBefore(initializer).isEmpty())
        assertEquals(listOf("first", "second"), DescriptionGlobals.declarationsBefore(result).map { it.name })
        val source = requireNotNull(DescriptionModel.forPlace(file)).files.single()
        assertEquals(setOf("first", "second"), source.topLevelGlobals.keys)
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
        assertNull(DescriptionGlobals.declarationBefore(identifiersNamed(file, "stale").last(), "stale"))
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

        assertNotNull(DescriptionGlobals.declarationBefore(reference, "helper"))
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

        assertNull(DescriptionGlobals.declarationBefore(reference, "sandbox_only"))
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
