package io.xmake.lang.lua.psi

import com.intellij.psi.PsiElement
import com.intellij.psi.ResolveState
import com.intellij.psi.scope.PsiScopeProcessor
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibility.isEnvironmentBound

class LuaLexicalNameResolverTest : XMakeTestCase() {

    fun testRepeatLocalShadowsOuterNameOnlyThroughTheUntilCondition() {
        code {
            """
            local ready = false
            repeat
                local ready = check(ready)
            until ready
            use(ready)
            """
        }.editor {
            val names = identifiers("ready")
            assertEquals(5, names.size)
            val (outer, inner, initializer, condition, after) = names
            assertSame(outer, LuaLexicalNameResolver.findVisibleLexicalDeclaration(initializer, "ready"))
            assertSame(inner, LuaLexicalNameResolver.findVisibleLexicalDeclaration(condition, "ready"))
            assertSame(outer, LuaLexicalNameResolver.findVisibleLexicalDeclaration(after, "ready"))
            assertEquals(listOf(inner), LuaNameVisibility.visibleBindings(condition))
        }
    }

    fun testChunkProcessDeclarationsDoesNotRepublishTopLevelBlockAfterLastParent() {
        configureXMakeLua(
            """
            local before = 1
            use(before)
            local after = 2
            """.trimIndent()
        )

        val place = singleCallee("use")
        val chunk = PsiTreeUtil.findChildOfType(myFixture.file, LuaChunk::class.java)
            ?: error("Expected chunk")
        val lastParent = PsiTreeUtil.getParentOfType(place, LuaBlock::class.java)
            ?: error("Expected top-level block")

        assertEquals(emptyList<String>(), processNames(chunk, lastParent, place))
    }

    fun testBlockProcessDeclarationsHonorsLastParent() {
        configureXMakeLua(
            """
            do
                local before = 1
                use(before)
                local after = 2
            end
            """.trimIndent()
        )

        val place = singleCallee("use")
        val block = PsiTreeUtil.getParentOfType(place, LuaBlock::class.java)
            ?: error("Expected block")
        val lastParent = PsiTreeUtil.getParentOfType(place, LuaStatement::class.java)
            ?: error("Expected call statement")

        assertEquals(listOf("before"), processNames(block, lastParent, place))
    }

    fun testLocalInitializerDoesNotSeeSameStatementDeclaration() {
        configureXMakeLua(
            """
            local import = import("core.base.json")
            import("core.base.option")
            """.trimIndent()
        )

        val calls = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaFunctionCall::class.java)
            .filter { it.calledFunction?.text == "import" }
            .sortedBy { it.textOffset }
        val initializerCallee = requireNotNull(calls.first().calledFunction)
        val laterCallee = requireNotNull(calls.last().calledFunction)

        assertFalse(
            LuaLexicalNameResolver.hasVisibleLexicalDeclaration(
                initializerCallee,
                "import",
                initializerCallee.textOffset
            )
        )
        assertTrue(
            LuaLexicalNameResolver.hasVisibleLexicalDeclaration(
                laterCallee,
                "import",
                laterCallee.textOffset
            )
        )
        val initializerVisibleNames =
            LuaNameVisibility.visibleBindings(initializerCallee, initializerCallee.textOffset)
                .map { it.name }
        assertFalse(initializerVisibleNames.contains("import"))
        assertEquals(
            listOf("import"),
            LuaNameVisibility.visibleBindings(laterCallee, laterCallee.textOffset)
                .map { it.name }
        )
    }

    fun testLocalInitializerDoesNotSeeSameStatementDeclarationThroughProcessDeclarations() {
        configureXMakeLua(
            """
            local import = import("core.base.json")
            """.trimIndent()
        )

        val place = singleCallee("import")
        val chunk = PsiTreeUtil.findChildOfType(myFixture.file, LuaChunk::class.java)
            ?: error("Expected chunk")
        val lastParent = PsiTreeUtil.getParentOfType(place, LuaStatement::class.java)
            ?: error("Expected local statement")

        assertFalse(processNames(chunk, lastParent, place).contains("import"))
    }

    fun testVisibleDeclarationsIncludesLocalWhenPlaceIsInsideStatementButBeforeOffsetIsAfterStatement() {
        configureXMakeLua(
            """
            local foo_value = 1

            """.trimIndent()
        )

        val declaration = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .single { it.name == "foo_value" }
        val statement = PsiTreeUtil.getParentOfType(declaration, LuaStatement::class.java)
            ?: error("Expected local statement")

        val visibleNames = LuaNameVisibility.visibleBindings(
            place = declaration,
            beforeOffset = statement.textRange.endOffset
        ).map { it.name }

        assertEquals(listOf("foo_value"), visibleNames)
    }

    /** The names a statement declares stay hidden from a use inside its own initializer,
     *  and the hiding holds while the query still reads the statement; past its end the
     *  declaration is visible again. */
    fun testSameInitializerDeclarationsHideUntilTheQueryPassesTheStatement() {
        configureXMakeLua(
            """
            local value = value()
            use(value)
            """.trimIndent()
        )

        val statement = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaStatement::class.java)
            .single { it.text.startsWith("local value") }
        val equalsOffset = statement.textRange.startOffset + statement.text.indexOf('=')
        val initializerCallee = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .single {
                it.name == "value" &&
                    it.textOffset > equalsOffset &&
                    PsiTreeUtil.getParentOfType(it, LuaStatement::class.java) == statement
            }
        val block = PsiTreeUtil.getParentOfType(initializerCallee, LuaBlock::class.java)
            ?: error("Expected top-level block")

        assertFalse(
            "the initializer's own use must not see the declaration",
            processNames(block, null, initializerCallee).contains("value")
        )
        assertFalse(
            "a query reading at the statement end is still reading the statement",
            LuaNameVisibility.visibleBindings(initializerCallee, statement.textRange.endOffset)
                .any { it.name == "value" }
        )
        assertTrue(
            "past the statement the declaration is visible again",
            LuaNameVisibility.visibleBindings(initializerCallee, statement.textRange.endOffset + 1)
                .any { it.name == "value" }
        )
    }

    fun testProcessVisibleLexicalDeclarationsUsesVisibilityOrderAndCanStop() {
        configureXMakeLua(
            """
            local outer = 1
            local shadow = 1
            do
                local inner = 2
                local shadow = 2
                use(shadow)
            end
            """.trimIndent()
        )

        val place = singleCallee("use")

        val allNames = mutableListOf<String>()
        val completed = LuaLexicalNameResolver.processVisibleLexicalDeclarations(
            place = place,
            processor = collectNames(allNames),
            beforeOffset = place.textOffset
        )
        assertTrue(completed)
        assertEquals(listOf("shadow", "inner", "shadow", "outer"), allNames)

        val firstTwo = mutableListOf<String>()
        val completedAfterLimit = LuaLexicalNameResolver.processVisibleLexicalDeclarations(
            place = place,
            processor = collectNames(firstTwo, limit = 2),
            beforeOffset = place.textOffset
        )
        assertFalse(completedAfterLimit)
        assertEquals(listOf("shadow", "inner"), firstTwo)
    }

    fun testFunctionParametersArePublishedFromBodyScopes() {
        run {
            configureXMakeLua(
                """
                local function build(target, source)
                    use(source)
                end
                """.trimIndent()
            )

            val place = singleCallee("use")
            val functionBody = PsiTreeUtil.getParentOfType(place, LuaFunctionBody::class.java)
                ?: error("Expected function body")

            val names = mutableListOf<String>()
            val completed = functionBody.processDeclarations(collectNames(names), ResolveState.initial(), null, place)
            assertTrue(completed)
            assertEquals(listOf("source", "target"), names)
        }

        run {
            configureXMakeLua(
                """
                local function build(target, source)
                    use(source)
                end
                """.trimIndent()
            )

            val place = singleCallee("use")
            val functionBody = PsiTreeUtil.getParentOfType(place, LuaFunctionBody::class.java)
                ?: error("Expected function body")
            val bodyBlock = PsiTreeUtil.getParentOfType(place, LuaBlock::class.java)
                ?: error("Expected function body block")

            assertEquals(listOf("source", "target"), processNames(functionBody, bodyBlock, place))
        }

        run {
            configureXMakeLua(
                """
                local function build(target, source)
                    do
                        use(source)
                    end
                end
                """.trimIndent()
            )

            val nestedPlace = singleCallee("use")

            val nestedProcessedNames = mutableListOf<String>()
            val nestedCompleted = LuaLexicalNameResolver.processVisibleLexicalDeclarations(
                place = nestedPlace,
                processor = collectNames(nestedProcessedNames),
                beforeOffset = nestedPlace.textOffset
            )

            assertTrue(nestedCompleted)
            assertEquals(listOf("source", "target"), nestedProcessedNames.filter { it == "source" || it == "target" })
        }

        run {
            configureXMakeLua(
                """
                local function build(target, source)
                    use(source)
                end
                """.trimIndent()
            )

            val parameterList = PsiTreeUtil.findChildOfType(myFixture.file, LuaParameterList::class.java)
                ?: error("Expected parameter list")
            val parameterPlace = PsiTreeUtil.findChildrenOfType(parameterList, LuaIdentifier::class.java)
                .single { it.name == "source" }
            val parameterFunctionBody = PsiTreeUtil.getParentOfType(parameterList, LuaFunctionBody::class.java)
                ?: error("Expected function body")

            assertEquals(emptyList<String>(), processNames(parameterFunctionBody, parameterList, parameterPlace))
        }
    }

    fun testRecoveredFunctionParametersAreVisibleOnlyThroughResolver() {
        configureXMakeLua(
            """
            on_load(function (target
                local t = target
                t:
            end)
            """.trimIndent()
        )

        val targetIdentifiers = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .filter { it.name == "target" }
            .sortedBy { it.textOffset }
        assertEquals(2, targetIdentifiers.size)
        val parameter = targetIdentifiers[0]
        val reference = targetIdentifiers[1]
        val functionBody = PsiTreeUtil.getParentOfType(reference, LuaFunctionBody::class.java)
            ?: error("Expected recovered function body")
        val bodyBlock = PsiTreeUtil.getParentOfType(reference, LuaBlock::class.java)
            ?: error("Expected recovered function body block")

        assertEquals(emptyList<String>(), processNames(functionBody, bodyBlock, reference))

        val declaration = LuaLexicalNameResolver.findVisibleLexicalDeclaration(
            reference,
            "target",
            reference.textOffset
        )

        assertEquals(parameter, declaration)
    }

    fun testNestedBlockSeesFunctionBodyLocalBeforeSameNamedParameter() {
        configureXMakeLua(
            """
            local function build(value)
                local value = 1
                do
                    use(value)
                end
            end
            """.trimIndent()
        )

        val identifiers = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .filter { it.name == "value" }
            .sortedBy { it.textOffset }
        assertEquals(3, identifiers.size)
        val localDeclaration = identifiers[1]
        val usage = identifiers[2]

        val declaration = LuaLexicalNameResolver.findVisibleLexicalDeclaration(
            usage,
            "value",
            usage.textOffset
        )

        assertEquals(localDeclaration, declaration)
        assertTrue(LuaIdentifierRoles.isLocalVariable(declaration!!))
    }

    fun testForLoopVariablesAreVisibleFromLoopBodies() {
        run {
            configureXMakeLua(
                """
                for _, name in ipairs(items) do
                    use(name)
                end
                """.trimIndent()
            )

            val argument = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
                .filter { it.name == "name" }
                .maxByOrNull { it.textOffset }
                ?: error("Expected name usage")
            val declaration = LuaLexicalNameResolver.findVisibleLexicalDeclaration(
                argument,
                "name",
                argument.textOffset
            )

            assertNotNull(declaration)
            assertTrue(LuaIdentifierRoles.isForLoopVariable(declaration!!))

            val loopBlock = PsiTreeUtil.getParentOfType(argument, LuaBlock::class.java)
                ?: error("Expected loop body")
            val names = mutableListOf<String>()
            val completed = loopBlock.processDeclarations(collectNames(names), ResolveState.initial(), null, argument)
            assertTrue(completed)
            assertEquals(listOf("name", "_"), names)
        }

        run {
            configureXMakeLua(
                """
                for i = start, stop do
                    use(i)
                end
                """.trimIndent()
            )

            val argument = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
                .filter { it.name == "i" }
                .maxByOrNull { it.textOffset }
                ?: error("Expected i usage")
            val loopBlock = PsiTreeUtil.getParentOfType(argument, LuaBlock::class.java)
                ?: error("Expected loop body")

            assertEquals(listOf("i"), processNames(loopBlock, null, argument))
        }

        run {
            configureXMakeLua(
                """
                for _, name in ipairs(items) do
                    local body = 1
                    use(name)
                end
                """.trimIndent()
            )

            val place = singleCallee("use")
            val loopBlock = PsiTreeUtil.getParentOfType(place, LuaBlock::class.java)
                ?: error("Expected loop body")
            val lastParent = PsiTreeUtil.getParentOfType(place, LuaStatement::class.java)
                ?: error("Expected call statement")

            assertEquals(listOf("body", "name", "_"), processNames(loopBlock, lastParent, place))
        }
    }

    fun testLocalFunctionDeclarationIsVisibleAfterDeclaration() {
        configureXMakeLua(
            """
            local function helper(value)
                return value
            end
            helper()
            """.trimIndent()
        )

        val place = singleCallee("helper")
        val declaration = LuaLexicalNameResolver.findVisibleLexicalDeclaration(
            place,
            "helper",
            place.textOffset
        )

        assertNotNull(declaration)
        assertTrue(LuaIdentifierRoles.isBindableFunctionDeclarationName(declaration!!))
    }

    fun testLocalFunctionBodySeesOwnLocalFunctionDeclaration() {
        configureXMakeLua(
            """
            local function helper()
                helper()
            end
            """.trimIndent()
        )

        val place = singleCallee("helper")
        val declaration = LuaLexicalNameResolver.findVisibleLexicalDeclaration(
            place,
            "helper",
            place.textOffset
        )

        assertNotNull(declaration)
        assertTrue(LuaIdentifierRoles.isBindableFunctionDeclarationName(declaration!!))
    }

    fun testAssignmentsAndBareFunctionsRespectLocalsAndParameters() {
        code {
            """
            local saved
            saved = 1
            function saved() end
            local function run(arg)
                arg = 2
                function arg() end
                use(saved, arg)
            end
            """
        }.editor {
            for (name in listOf("saved", "arg")) {
                val names = identifiers(name)
                assertEquals(4, names.size)
                for (identifier in names.drop(1)) {
                    assertFalse(identifier.isEnvironmentBound())
                    assertSame(names.first(), LuaNameVisibility.resolveBinding(identifier))
                    assertSame(names.first(), LuaNameVisibility.resolveBinding(identifier, environment = null))
                }
            }
        }
    }

    fun testEnvironmentReassignmentBecomesVisibleAfterItsInitializer() {
        code {
            """
            function helper() end
            helper = helper()
            use(helper)
            """
        }.editor {
            val (function, assignment, initializer, use) = identifiers("helper")
            assertTrue(function.isEnvironmentBound())
            assertTrue(assignment.isEnvironmentBound())
            assertSame(function, LuaNameVisibility.resolveBinding(initializer))
            assertSame(assignment, LuaNameVisibility.resolveBinding(use))
            assertEquals(listOf(assignment), LuaNameVisibility.visibleBindings(use))
            assertNull(LuaNameVisibility.resolveBinding(use, environment = null))
        }
    }

    private fun singleCallee(name: String): LuaIdentifier {
        val call = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaFunctionCall::class.java)
            .single { it.calledFunction?.text == name }
        return requireNotNull(call.calledFunction)
    }

    private fun processNames(scope: PsiElement, lastParent: PsiElement?, place: PsiElement): List<String> {
        val names = mutableListOf<String>()
        val completed = scope.processDeclarations(collectNames(names), ResolveState.initial(), lastParent, place)
        assertTrue(completed)
        return names
    }

    private fun collectNames(names: MutableList<String>, limit: Int? = null): PsiScopeProcessor =
        object : PsiScopeProcessor {
            override fun execute(element: PsiElement, state: ResolveState): Boolean {
                names += (element as LuaIdentifier).name
                return limit == null || names.size < limit
            }
        }
}
