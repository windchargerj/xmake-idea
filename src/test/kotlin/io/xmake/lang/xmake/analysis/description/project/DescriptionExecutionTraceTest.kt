package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.identifiers.ReferenceTarget

/** Only writes and includes guaranteed to execute enter the shared description. */
class DescriptionExecutionTraceTest : XMakeTestCase() {

    fun testReadsInAnIncludedFunctionFollowTheExecutingCallAndItsWrites() {
        val defs = myFixture.addFileToProject(
            "defs/xmake.lua",
            """
            function configure()
                local before = marker
                marker = marker + 1
                local after = marker
            end
            """.trimIndent(),
        )
        val root = configureXMakeLua("includes('defs')\nmarker = 1\nconfigure()\nlocal outside = marker")
        val (initial, outside) = identifiersNamed(root, "marker")
        val (before, replacement, initializer, after) = identifiersNamed(defs, "marker")
        assertEquals(ReferenceTarget.Declaration(initial), IdentifierReferenceQuery.resolve(before))
        assertEquals(ReferenceTarget.Declaration(initial), IdentifierReferenceQuery.resolve(initializer))
        assertEquals(ReferenceTarget.Declaration(replacement), IdentifierReferenceQuery.resolve(after))
        assertEquals(ReferenceTarget.Declaration(replacement), IdentifierReferenceQuery.resolve(outside))
    }

    fun testRepeatedCallsKeepTheFirstReadAndSkipUncalledBodies() {
        val file = configureXMakeLua(
            """
            local function read() local seen = marker end
            local function idle() marker = 0 end
            marker = 1
            read()
            marker = 2
            read()
            """.trimIndent(),
        )
        val (use, _, first, _) = identifiersNamed(file, "marker")
        assertEquals(ReferenceTarget.Declaration(first), IdentifierReferenceQuery.resolve(use))
    }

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
        assertTrue(DescriptionGlobals.writesBefore(innerCall, innerCall.textOffset).none())
        val innerWrite = identifiersNamed(root, "inner_write").single()
        val (outerWrite, seen) = identifiersNamed(root, "outer_write")
        assertEquals(listOf(outerWrite, innerWrite), DescriptionGlobals.writesBefore(seen, seen.textOffset).toList())
        assertEquals(ReferenceTarget.Declaration(outerWrite), IdentifierReferenceQuery.resolve(seen))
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
        assertTrue(DescriptionGlobals.writesBefore(childWrite, childWrite.textOffset).none())
        assertEquals(listOf(childWrite), DescriptionGlobals.writesBefore(rootWrite, rootWrite.textOffset).toList())
        assertEquals(
            listOf(childWrite, rootWrite, childWrite),
            DescriptionGlobals.writesBefore(seen, seen.textOffset).toList(),
        )
        assertEquals(ReferenceTarget.Declaration(childWrite), IdentifierReferenceQuery.resolve(seen))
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
        assertEquals(ReferenceTarget.Declaration(first), IdentifierReferenceQuery.resolve(seen))
        assertEquals(listOf(first), DescriptionGlobals.writesBefore(seen, seen.textOffset).toList())
        assertEquals(ReferenceTarget.Declaration(second), IdentifierReferenceQuery.resolve(after))
    }

    fun testMultipleAssignmentPublishesOnlyTheEnvironmentTargetsAfterTheInitializer() {
        val file = configureXMakeLua(
            """
            local saved
            saved, first, second = 1, 2, first
            local result = second
            """.trimIndent(),
        )
        val (first, initializer) = identifiersNamed(file, "first")
        val (second, result) = identifiersNamed(file, "second")
        assertTrue(DescriptionGlobals.writesBefore(initializer, initializer.textOffset).none())
        assertNull(IdentifierReferenceQuery.resolve(initializer))
        assertEquals(listOf(second, first), DescriptionGlobals.writesBefore(result, result.textOffset).toList())
        assertEquals(ReferenceTarget.Declaration(second), IdentifierReferenceQuery.resolve(result))
    }

    fun testAReplacedFunctionDoesNotRunItsOldBody() {
        val replacement = myFixture.addFileToProject("replacement/xmake.lua", "helper = function() end")
        val file = configureXMakeLua(
            """
            function helper() stale = 1 end
            includes("replacement")
            helper()
            local result = stale
            """.trimIndent(),
        )
        val (oldHelper, call) = identifiersNamed(file, "helper")
        val newHelper = identifiersNamed(replacement, "helper").single()
        assertEquals(ReferenceTarget.Declaration(newHelper), IdentifierReferenceQuery.resolve(call))
        val result = identifiersNamed(file, "stale").last()
        assertNull(IdentifierReferenceQuery.resolve(result))
        assertEquals(listOf(newHelper, oldHelper), DescriptionGlobals.writesBefore(result, result.textOffset).toList())
    }

    fun testCallingANonFunctionDoesNotFallBackToAnOlderFunction() {
        val replacement = myFixture.addFileToProject("replacement/xmake.lua", "helper = 42")
        val file = configureXMakeLua(
            """
            function helper() stale = 1 end
            includes("replacement")
            helper()
            """.trimIndent(),
        )
        val (oldHelper, call) = identifiersNamed(file, "helper")
        val newHelper = identifiersNamed(replacement, "helper").single()
        assertEquals(ReferenceTarget.Declaration(newHelper), IdentifierReferenceQuery.resolve(call))

        // The call fails. Inspect the trace without assuming a subsequent statement can run.
        val model = requireNotNull(DescriptionModel.forPlace(file))
        assertEquals(listOf(newHelper, oldHelper), model.globalWritesBefore(file.virtualFile, file.textLength).toList())
    }

    fun testOnlyGuaranteedWritesReplaceAnIncludedGlobal() {
        val defaults = myFixture.addFileToProject("defaults/xmake.lua", "shared = 1")
        val file = configureXMakeLua(
            """
            includes("defaults")
            if false then shared = 2 end
            if is_plat("windows") then shared = 3 end
            local before = shared
            if true then shared = 4 end
            local after = shared
            """.trimIndent(),
        )
        val initial = identifiersNamed(defaults, "shared").single()
        val (_, _, before, replacement, after) = identifiersNamed(file, "shared")

        assertEquals(ReferenceTarget.Declaration(initial), IdentifierReferenceQuery.resolve(before))
        assertEquals(ReferenceTarget.Declaration(replacement), IdentifierReferenceQuery.resolve(after))
        assertEquals(listOf(replacement, initial), DescriptionGlobals.writesBefore(after, after.textOffset).toList())
    }

    fun testLocalShadowsAnIncludedGlobalOnlyAfterItsInitializer() {
        val defaults = myFixture.addFileToProject("defaults/xmake.lua", "shared = 42")
        val file = configureXMakeLua(
            """
            includes("defaults")
            do
                local shared = shared
                shared = 2
                local inside = shared
            end
            local outside = shared
            """.trimIndent(),
        )
        val global = identifiersNamed(defaults, "shared").single()
        val (local, initializer, assignment, inside, outside) = identifiersNamed(file, "shared")

        assertEquals(ReferenceTarget.Declaration(global), IdentifierReferenceQuery.resolve(initializer))
        assertEquals(ReferenceTarget.Declaration(local), IdentifierReferenceQuery.resolve(assignment))
        assertEquals(ReferenceTarget.Declaration(local), IdentifierReferenceQuery.resolve(inside))
        assertEquals(ReferenceTarget.Declaration(global), IdentifierReferenceQuery.resolve(outside))
        assertEquals(listOf(global), DescriptionGlobals.writesBefore(outside, outside.textOffset).toList())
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
        val root = configureXMakeLua(
            """
            target("callback", function() helper = 1 end)
            includes("callback-sub")
            """.trimIndent(),
        )

        val reference = identifiersNamed(sub, "helper").single()
        val write = identifiersNamed(root, "helper").single()
        assertEquals(ReferenceTarget.Declaration(write), IdentifierReferenceQuery.resolve(reference))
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
        assertNull(IdentifierReferenceQuery.resolve(reference))
        assertTrue(DescriptionGlobals.writesBefore(reference, reference.textOffset).none())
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
