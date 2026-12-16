package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.identifiers.ReferenceTarget

class DescriptionCallDispatchTest : XMakeTestCase() {
    fun testGlobalIncludesReplacesTheBuiltinOnlyAfterTheDefinition() {
        myFixture.addFileToProject("before/xmake.lua", "target('before') target_end()")
        myFixture.addFileToProject("sub/xmake.lua", "target('ghost') target_end()")
        val file = configureXMakeLua(
            """
            includes("before")
            function includes() marker = 1 end
            includes("s<caret>ub")
            local result = marker
            """.trimIndent(),
        )

        assertReadsWrite(file, "marker")
        assertEquals(listOf("before"), XMakeDeclarations.shortNames(file, "target"))
        assertNull(file.findReferenceAt(myFixture.caretOffset))
    }

    fun testLocalIncludesShadowsTheGlobalOnlyInsideItsBlock() {
        myFixture.addFileToProject("sub/xmake.lua", "target('ghost') target_end()")
        val file = configureXMakeLua(
            """
            function includes() from_global = 1 end
            do
                local function includes() from_local = 1 end
                includes("sub")
            end
            includes("sub")
            local a, b = from_local, from_global
            """.trimIndent(),
        )

        assertReadsWrite(file, "from_local")
        assertReadsWrite(file, "from_global")
        assertTrue(XMakeDeclarations.shortNames(file, "target").isEmpty())
    }

    fun testReassigningALocalChangesItsBodyWithoutPublishingAGlobal() {
        myFixture.addFileToProject("sub/xmake.lua", "target('loaded') target_end()")
        val file = configureXMakeLua(
            """
            do
                local includes
                function includes() first = 1 end
                includes("sub")
                includes = function() second = 2 end
                includes("sub")
            end
            includes("sub")
            local a, b = first, second
            """.trimIndent(),
        )

        assertReadsWrite(file, "first")
        assertReadsWrite(file, "second")
        assertEquals(listOf("loaded"), XMakeDeclarations.declarationSites(file).map { it.key.name })
    }

    fun testAnIncludedFunctionCanReplaceTheNextInclude() {
        val definitions = myFixture.addFileToProject(
            "defs/xmake.lua",
            """
            local function record() marker = 1 end
            includes = function() record() end
            """.trimIndent(),
        )
        myFixture.addFileToProject("sub/xmake.lua", "target('ghost') target_end()")
        val file = configureXMakeLua(
            """
            includes("defs")
            includes("sub")
            local result = marker
            """.trimIndent(),
        )

        val write = identifiers(definitions, "marker").single()
        val read = identifiers(file, "marker").single()
        assertEquals(ReferenceTarget.Declaration(write), IdentifierReferenceQuery.resolve(read))
        assertTrue(XMakeDeclarations.shortNames(file, "target").isEmpty())
    }

    fun testNonFunctionWriteHidesBuiltinButArgumentsStillRun() {
        myFixture.addFileToProject("sub/xmake.lua", "target('ghost') target_end()")
        val file = configureXMakeLua(
            """
            local function argument() target("evaluated") target_end() end
            includes = false
            includes("sub", argument())
            """.trimIndent(),
        )

        assertEquals(listOf("evaluated"), XMakeDeclarations.shortNames(file, "target"))
    }

    fun testArgumentCanReplaceTheNextCalleeButNotTheCurrentOne() {
        myFixture.addFileToProject("sub/xmake.lua", "target('loaded') target_end()")
        val file = configureXMakeLua(
            """
            local function replace()
                function includes() marker = 1 end
            end
            includes("sub", replace())
            local before = marker
            includes("sub")
            local after = marker
            """.trimIndent(),
        )

        val (write, before, after) = identifiers(file, "marker")
        assertNull(IdentifierReferenceQuery.resolve(before))
        assertEquals(ReferenceTarget.Declaration(write), IdentifierReferenceQuery.resolve(after))
        assertEquals(listOf("loaded"), XMakeDeclarations.declarationSites(file).map { it.key.name })
    }

    fun testOverriddenScopeEntryDoesNotRegisterNamesOrInvokeCallbacks() {
        val file = configureXMakeLua(
            """
            function target() marker = 1 end
            local function named() option("named") end
            target("first", named)
            target("second", function() option("inline") end)
            local seen = marker
            """.trimIndent(),
        )

        assertReadsWrite(file, "marker")
        assertTrue(XMakeDeclarations.declarationSites(file).isEmpty())
        val name = PsiTreeUtil.findChildrenOfType(file, LuaString::class.java).single { it.text == "\"first\"" }
        assertNull(XMakeDeclarations.declarationStringAt(name))
    }

    fun testOverriddenReferenceApiDoesNotNavigateToAnExistingTarget() {
        val file = configureXMakeLua(
            """
            target("lib")
            target_end()
            function add_deps() marker = 1 end
            target("app")
                add_deps("lib")
            target_end()
            local seen = marker
            """.trimIndent(),
        )

        assertReadsWrite(file, "marker")
        val reference = PsiTreeUtil.findChildrenOfType(file, LuaString::class.java).last()
        assertFalse(XMakeDeclarations.isReferenceString(reference))
        assertNull(XMakeDeclarations.navigationTarget(project, reference))
        assertTrue(XMakeDeclarations.resolvedReferences(file).isEmpty())
    }

    fun testOverriddenDirectoryApisHaveOnlyTheirLuaEffects() {
        myFixture.addFileToProject("vendor/module.lua", "")
        myFixture.addFileToProject("tools/clang/modules/module.lua", "")
        val file = configureXMakeLua(
            """
            function add_moduledirs() modules = 1 end
            function add_toolchaindirs() tools = 1 end
            add_moduledirs("vendor")
            add_toolchaindirs("tools")
            local a, b = modules, tools
            """.trimIndent(),
        )

        assertReadsWrite(file, "modules")
        assertReadsWrite(file, "tools")
        assertTrue(requireNotNull(DescriptionModel.forPlace(file)).moduleDirectories.isEmpty())
    }

    fun testScopeCallbackIsCapturedBeforeLaterArgumentsAndRunsAfterThem() {
        val file = configureXMakeLua(
            """
            function body() marker = 1 end
            local function replace()
                function body() wrong = 1 end
                marker = 2
            end
            target("demo", body, replace())
            local seen = marker
            local missing = wrong
            """.trimIndent(),
        )

        val (first, _, seen) = identifiers(file, "marker")
        assertEquals(ReferenceTarget.Declaration(first), IdentifierReferenceQuery.resolve(seen))
        assertNull(IdentifierReferenceQuery.resolve(identifiers(file, "wrong").last()))
    }

    fun testInlineCallbackRunsAfterArgumentEvaluationAndLeavesScriptHooksDeferred() {
        val file = configureXMakeLua(
            """
            local function argument() marker = 1 end
            target("demo", function()
                marker = 2
                on_load(function() marker = 3 end)
            end, argument())
            local seen = marker
            """.trimIndent(),
        )

        val (_, inlineWrite, _, seen) = identifiers(file, "marker")
        assertEquals(ReferenceTarget.Declaration(inlineWrite), IdentifierReferenceQuery.resolve(seen))
    }

    fun testLaterArgumentCannotSeeTheInlineCallbackWrite() {
        val file = configureXMakeLua(
            """
            marker = 1
            target("demo", function()
                marker = 2
                local inside = marker
            end, marker)
            local after = marker
            """.trimIndent(),
        )

        val (initial, replacement, inside, argument, after) = identifiers(file, "marker")
        assertEquals(ReferenceTarget.Declaration(initial), IdentifierReferenceQuery.resolve(argument))
        assertEquals(ReferenceTarget.Declaration(replacement), IdentifierReferenceQuery.resolve(inside))
        assertEquals(ReferenceTarget.Declaration(replacement), IdentifierReferenceQuery.resolve(after))
    }

    fun testIncludedReplacementChangesTheSharedCallButNotTheFirstOrdinaryRead() {
        val replacement = myFixture.addFileToProject("replacement/xmake.lua", "helper = function() second = 2 end")
        val file = configureXMakeLua(
            """
            function use()
                local saved = helper
                helper()
            end
            function helper() first = 1 end
            use()
            includes("replacement")
            use()
            local a, b = first, second
            """.trimIndent(),
        )

        assertReadsWrite(file, "first")
        val write = identifiers(replacement, "second").single()
        val seen = identifiers(file, "second").single()
        assertEquals(ReferenceTarget.Declaration(write), IdentifierReferenceQuery.resolve(seen))

        val (read, call, first) = identifiers(file, "helper")
        val second = identifiers(replacement, "helper").single()
        assertEquals(ReferenceTarget.Declaration(first), IdentifierReferenceQuery.resolve(read))
        assertNull(requireNotNull(file.findReferenceAt(call.textOffset)).resolve())
        assertTrue(DescriptionModel.hasAmbiguousCallsFor(first))
        assertTrue(DescriptionModel.hasAmbiguousCallsFor(second))
    }

    fun testRepeatedLoadsOfOneDefinitionStillGiveTheCallOneNavigationTarget() {
        val defs = myFixture.addFileToProject("defs/xmake.lua", "function helper() end")
        val file = configureXMakeLua(
            """
            function use() helper() end
            includes("defs")
            use()
            includes("defs")
            use()
            """.trimIndent(),
        )

        val definition = identifiers(defs, "helper").single()
        val call = identifiers(file, "helper").single()
        assertEquals(ReferenceTarget.Declaration(definition), IdentifierReferenceQuery.resolve(call))
        assertFalse(DescriptionModel.hasAmbiguousCallsFor(definition))
    }

    fun testSeparateCallsOnEitherSideOfAReplacementHaveDistinctTargets() {
        val file = configureXMakeLua(
            """
            function helper() end
            helper()
            function helper() end
            helper()
            """.trimIndent(),
        )

        val (first, before, second, after) = identifiers(file, "helper")
        assertEquals(ReferenceTarget.Declaration(first), IdentifierReferenceQuery.resolve(before))
        assertEquals(ReferenceTarget.Declaration(second), IdentifierReferenceQuery.resolve(after))
        assertFalse(DescriptionModel.hasAmbiguousCallsFor(first))
        assertFalse(DescriptionModel.hasAmbiguousCallsFor(second))
    }

    fun testRepeatedLoadResolvesTheSameCallAgainstEachEntryEnvironment() {
        val sub = myFixture.addFileToProject("sub/xmake.lua", "target('first') target_end()")
        val file = configureXMakeLua(
            """
            includes("sub")
            function target() marker = 1 end
            includes("sub")
            local seen = marker
            """.trimIndent(),
        )

        assertReadsWrite(file, "marker")
        assertEquals(listOf("first"), XMakeDeclarations.declarationSites(file).map { it.key.name })
        val target = identifiers(sub, "target").single()
        assertTrue(DescriptionModel.hasAmbiguousCallsFor(identifiers(file, "target").single()))
        assertNull(requireNotNull(sub.findReferenceAt(target.textOffset)).resolve())
    }

    fun testNestedSameNameReplacesTheCapturedLocalOnlyAfterTheFirstCall() {
        val file = configureXMakeLua(
            """
            local function build()
                first = 1
                function build() second = 2 end
            end
            build()
            build()
            local a, b = first, second
            """.trimIndent(),
        )
        assertReadsWrite(file, "first")
        assertReadsWrite(file, "second")
        val (declaration, _, first, second) = identifiers(file, "build")
        assertEquals(ReferenceTarget.Declaration(declaration), IdentifierReferenceQuery.resolve(first))
        assertEquals(ReferenceTarget.Declaration(declaration), IdentifierReferenceQuery.resolve(second))
    }

    fun testFunctionAssignmentsKeepTheirSlotsAndIgnoreMemberTargets() {
        val file = configureXMakeLua(
            """
            local obj = {}
            local left, right = function() unused = 1 end, function() chosen = 1 end
            obj.slot, last = function() member = 1 end, (function() grouped = 1 end)
            right()
            last()
            local a, b, c, d = unused, chosen, member, grouped
            """.trimIndent(),
        )
        assertReadsWrite(file, "chosen")
        assertReadsWrite(file, "grouped")
        assertNull(IdentifierReferenceQuery.resolve(identifiers(file, "unused").last()))
        assertNull(IdentifierReferenceQuery.resolve(identifiers(file, "member").last()))
    }

    private fun assertReadsWrite(file: PsiFile, name: String) {
        val (write, read) = identifiers(file, name)
        assertEquals(name, ReferenceTarget.Declaration(write), IdentifierReferenceQuery.resolve(read))
    }

    private fun identifiers(file: PsiFile, name: String): List<LuaIdentifier> =
        PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).filter { it.name == name }
}
