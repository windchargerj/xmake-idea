package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.identifiers.ReferenceTarget
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

class ShadowedScopeTest : XMakeTestCase() {
    fun testBuiltinOptionStillRestrictsSetKindBeforeAReplacement() {
        configureXMakeLua("option('f')\nset_ki<caret>nd('binary')\nfunction option() end")
        checkSetKind(inBuiltinOption = true)
    }

    fun testSameFileOverrideKeepsSetKindAtRoot() {
        configureXMakeLua("function option() end\noption('f')\nset_ki<caret>nd('binary')")
        checkSetKind(inBuiltinOption = false)
    }

    fun testIncludedOverrideKeepsSetKindAtRoot() {
        myFixture.addFileToProject("defs/xmake.lua", "function option() end")
        configureXMakeLua("includes('defs')\noption('f')\nset_ki<caret>nd('binary')")
        checkSetKind(inBuiltinOption = false)
    }

    fun testEditingOnlyTheIncludedDefinitionChangesTheRootScope() {
        val defs = myFixture.addFileToProject("defs/xmake.lua", "local function option() end")
        configureXMakeLua("includes('defs')\noption('f')\nset_ki<caret>nd('binary')")
        val manager = PsiDocumentManager.getInstance(project)
        val document = requireNotNull(manager.getDocument(defs))
        fun replaceDefinition(text: String) {
            WriteCommandAction.runWriteCommandAction(project) { document.replaceString(0, document.textLength, text) }
            manager.commitDocument(document)
        }

        checkSetKind(inBuiltinOption = true)
        replaceDefinition("function option() end")
        checkSetKind(inBuiltinOption = false)
        replaceDefinition("local function option() end")
        checkSetKind(inBuiltinOption = true)
    }

    fun testOverriddenTargetDoesNotReplaceAnActiveOption() {
        val file = configureXMakeLua("function target() end\noption('f')\ntarget('app')\nset_ki<caret>nd('binary')")
        val call = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java).single { it.calleeName == "target" }
        assertEquals(
            ApiLookupView.configuration(ConfigurationScopeKind.OPTION),
            LookupContext.forIdentifier(requireNotNull(call.calledFunction)),
        )
        checkSetKind(inBuiltinOption = true)
    }

    fun testOverriddenNamespaceDoesNotQualifyAnIncludedTarget() {
        myFixture.addFileToProject("defs/xmake.lua", "function namespace() end")
        myFixture.addFileToProject("lib/xmake.lua", "target('core') target_end()")
        val file = configureXMakeLua("includes('defs')\nnamespace('ghost')\nincludes('lib')")
        assertEquals(
            listOf(XMakeDeclarations.DeclarationKey("target", emptyList(), "core")),
            XMakeDeclarations.keys(file, "target"),
        )
    }

    fun testSameNamespaceCallIsBuiltinOnlyOnTheFirstLoad() {
        myFixture.addFileToProject("shared/xmake.lua", "namespace('n')\nincludes('lib')")
        myFixture.addFileToProject("shared/lib/xmake.lua", "target('core') target_end()")
        val file = configureXMakeLua("includes('shared')\nfunction namespace() end\nincludes('shared')")
        val sites = XMakeDeclarations.declarationSites(file).filter { it.key.name == "core" }
        assertEquals(listOf(listOf("n"), emptyList()), sites.map { it.key.namespacePath })
    }

    fun testMixedOptionDoesNotProveARestrictionOrLoseTheBuiltinDeclaration() {
        val shared = myFixture.addFileToProject("shared/xmake.lua", "option('f')\nset_kind('binary')")
        val root = configureXMakeLua("includes('shared')\nfunction option() end\nincludes('shared')")
        val call = PsiTreeUtil.findChildrenOfType(shared, LuaIdentifier::class.java).single { it.name == "set_kind" }
        assertEquals(
            setOf(ExecutionScope.Description(), ExecutionScope.Configuration(setOf(ConfigurationScopeKind.OPTION))),
            LookupContext.forIdentifier(call).possibleScopes.toSet(),
        )
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
        assertEquals(listOf("f"), XMakeDeclarations.declarationSites(root).map { it.key.name })
    }

    fun testFunctionReadsTheGlobalAtInvocationForNavigationAndScope() {
        val file = configureXMakeLua(
            """
            local function configure()
                local saved = option
                option("f")
                set_ki<caret>nd("binary")
            end
            function option() end
            configure()
            """.trimIndent(),
        )
        val (read, use, definition) = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .filter { it.name == "option" }.sortedBy { it.textOffset }
        assertEquals(ReferenceTarget.Declaration(definition), IdentifierReferenceQuery.resolve(read))
        assertEquals(ReferenceTarget.Declaration(definition), IdentifierReferenceQuery.resolve(use))
        checkSetKind(inBuiltinOption = false)
        assertTrue(XMakeDeclarations.keys(file, "option").isEmpty())
    }

    fun testCrossFileCallerChainReachesTheActiveConfiguration() {
        val defs = myFixture.addFileToProject("defs/xmake.lua", "function configure() set_kind('binary') end")
        myFixture.addFileToProject("bridge/xmake.lua", "function bridge() configure() end")
        configureXMakeLua("includes('defs')\nincludes('bridge')\noption('f')\nbridge()")
        val call = PsiTreeUtil.findChildrenOfType(defs, LuaIdentifier::class.java).single { it.name == "set_kind" }
        val option = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.OPTION))
        assertEquals(ApiLookupView.Callers(listOf(option)), LookupContext.forIdentifier(call))
    }

    fun testShadowedEndDoesNotCloseTheOptionOrPairAtEndOfFile() {
        val file = configureXMakeLua("function option_end() end\noption('f')\noption_end()")
        assertEquals(ConfigurationScopeKind.OPTION, LookupContext.at(file, file.textLength).commonDescriptionApiScopeKind)
        assertTrue(DomainRegionCalls.closedScopes(file).none())
    }

    fun testIncludedOverrideDisablesScriptRegistration() {
        myFixture.addFileToProject("defs/xmake.lua", "function on_load() end")
        val call = identifierAtCaret("includes('defs')\non_load(function() set_ki<caret>nd('binary') end)")
        assertTrue(LookupContext.forIdentifier(call) is ApiLookupView.UnknownCallers)
    }

    fun testOverriddenTargetDoesNotOwnItsTableOrTableHooks() {
        val file = configureXMakeLua(
            "function target() end\ntarget('app', {on_load = function() set_ki<caret>nd('binary') end})",
        )
        val key = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).single { it.name == "on_load" }
        assertNull(ScopeTable.keyAt(key))
        assertFalse(LookupContext.forIdentifier(identifierAtCaret()).hasScriptScope)
    }

    fun testUnloadedFileUsesItsOwnDefinitionsForStructuralCalls() {
        configureXMakeLua("function option() end")
        val other = myFixture.addFileToProject(
            "other/xmake.lua",
            "option('first')\noption_end()\nfunction option() end\noption('second')\nset_kind('binary')",
        )
        val names = PsiTreeUtil.findChildrenOfType(other, LuaIdentifier::class.java)
        val end = names.single { it.name == "option_end" }
        assertEquals(ConfigurationScopeKind.OPTION, LookupContext.forIdentifier(end).commonDescriptionApiScopeKind)
        assertEquals(ApiLookupView.DESCRIPTION_GLOBAL_ROOT, LookupContext.forIdentifier(names.single { it.name == "set_kind" }))
    }

    fun testNestedFunctionDoesNotSupplyTheNameOfItsOuterInitializer() {
        val call = identifierAtCaret(
            """
            local configure = function()
                function unrelated() end
                set_ki<caret>nd("binary")
            end
            target("demo")
            configure()
            """.trimIndent(),
        )
        assertEquals(ConfigurationScopeKind.TARGET, LookupContext.forIdentifier(call).commonDescriptionApiScopeKind)
    }

    fun testLocalReassignmentKeepsEachBodyInItsOwnCallingScope() {
        val file = configureXMakeLua(
            """
            local configure = function() first() end
            target("app")
            configure()
            configure = function() second() end
            option("f")
            configure()
            """.trimIndent(),
        )
        val names = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
        fun kind(name: String) = LookupContext.forIdentifier(names.single { it.name == name }).commonDescriptionApiScopeKind
        assertEquals(ConfigurationScopeKind.TARGET, kind("first"))
        assertEquals(ConfigurationScopeKind.OPTION, kind("second"))
        val (declaration, _, _, use) = names.filter { it.name == "configure" }.sortedBy { it.textOffset }
        assertEquals(ReferenceTarget.Declaration(declaration), IdentifierReferenceQuery.resolve(use))
    }

    fun testEditorCopyResolvesTheAssignmentWithoutBorrowingOriginalCallSites() {
        val source = "local configure\nconfigure = function() set_kind('binary') end\ntarget('app')\nconfigure()"
        val original = configureXMakeLua(source)
        fun scope(file: PsiFile): ConfigurationScopeKind? {
            val call = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).single { it.name == "set_kind" }
            return LookupContext.forIdentifier(call).commonDescriptionApiScopeKind
        }

        assertEquals(ConfigurationScopeKind.TARGET, scope(original))
        val copy = original.copy() as PsiFile
        assertSame(original, copy.originalFile)
        val target = PsiTreeUtil.findChildrenOfType(copy, LuaFunctionCall::class.java).single { it.calleeName == "target" }
        val snippet = PsiFileFactory.getInstance(project).createFileFromText(original.name, original.fileType, "option('app')")
        val option = requireNotNull(PsiTreeUtil.findChildOfType(snippet, LuaFunctionCall::class.java))
        WriteCommandAction.runWriteCommandAction(project) { target.replace(option) }

        assertEquals(source.replace("target('app')", "option('app')"), copy.text)
        assertEquals(source, original.text)
        assertEquals(ConfigurationScopeKind.OPTION, scope(copy))
        assertEquals(ConfigurationScopeKind.TARGET, scope(original))
    }

    fun testCrossFileFunctionReadsTheReplacementAtTheCallSite() {
        val defs = myFixture.addFileToProject("defs/xmake.lua", "function configure() option('f') set_kind('binary') end")
        val root = configureXMakeLua("includes('defs')\nfunction option() end\ntarget('app')\nconfigure()")
        val definition = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java).single { it.name == "option" }
        val names = PsiTreeUtil.findChildrenOfType(defs, LuaIdentifier::class.java)
        val use = names.single { it.name == "option" }
        assertEquals(ReferenceTarget.Declaration(definition), IdentifierReferenceQuery.resolve(use))
        val call = names.single { it.name == "set_kind" }
        assertEquals(ConfigurationScopeKind.TARGET, LookupContext.forIdentifier(call).commonDescriptionApiScopeKind)
        assertTrue(XMakeDeclarations.keys(root, "option").isEmpty())
    }

    fun testNamedCallbackUsesTheIncludedReplacementAndClosesOnReturn() {
        val defs = myFixture.addFileToProject("defs/xmake.lua", "function configure() replacement() end")
        val root = configureXMakeLua(
            """
            function configure() original() end
            includes("defs")
            option("f", configure)
            set_ki<caret>nd("binary")
            """.trimIndent(),
        )
        val original = PsiTreeUtil.findChildrenOfType(root, LuaIdentifier::class.java).single { it.name == "original" }
        val replacement = PsiTreeUtil.findChildrenOfType(defs, LuaIdentifier::class.java).single { it.name == "replacement" }
        assertTrue(LookupContext.forIdentifier(original) is ApiLookupView.UnknownCallers)
        assertEquals(ConfigurationScopeKind.OPTION, LookupContext.forIdentifier(replacement).commonDescriptionApiScopeKind)
        checkSetKind(inBuiltinOption = false)
    }

    fun testCrossFileRecursionReusesStructuralCallers() {
        val defs = myFixture.addFileToProject("defs/xmake.lua", "function other() first() end")
        val call = identifierAtCaret(
            """
            includes("defs")
            function first()
                set_ki<caret>nd("binary")
                other()
            end
            target("app")
            first()
            """.trimIndent(),
        )
        val other = PsiTreeUtil.findChildrenOfType(defs, LuaIdentifier::class.java).single { it.name == "first" }
        val expected = ApiLookupView.Callers(listOf(ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET))))
        assertEquals(expected, LookupContext.forIdentifier(call))
        assertEquals(expected, LookupContext.forIdentifier(other))
    }

    fun testShadowedIncompleteCallDoesNotOpenARecoveryScope() {
        val file = configureXMakeLua("function option() end\noption(")
        assertEquals(ApiLookupView.DESCRIPTION_GLOBAL_ROOT, LookupContext.at(file, file.textLength))
        assertTrue(file.xmakeScopes().issues.isEmpty())
    }

    fun testNamedNamespaceCallbackQualifiesItsIncludeOnly() {
        myFixture.addFileToProject("lib/xmake.lua", "target('inside') target_end()")
        val file = configureXMakeLua(
            "local function configure() includes('lib') end\nnamespace('n', configure)\ntarget('after')",
        )
        val paths = XMakeDeclarations.keys(file, "target").associate { it.name to it.namespacePath }
        assertEquals(mapOf("inside" to listOf("n"), "after" to emptyList()), paths)
    }

    fun testNamedCallbackThenArrayKeepsBothReturnPaths() {
        checkMixedBody("function body() end", "body = {'item'}")
    }

    fun testArrayThenNamedCallbackKeepsBothReturnPaths() {
        checkMixedBody("body = {'item'}", "function body() end")
    }

    private fun checkMixedBody(first: String, second: String) {
        val file = myFixture.addFileToProject("shared/xmake.lua", "option('f', body)\nset_kind('binary')")
        configureXMakeLua("$first\nincludes('shared')\n$second\nincludes('shared')")
        val call = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).single { it.name == "set_kind" }
        assertEquals(
            setOf(ExecutionScope.Description(), ExecutionScope.Configuration(setOf(ConfigurationScopeKind.OPTION))),
            LookupContext.forIdentifier(call).possibleScopes.toSet(),
        )
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
    }

    fun testNamedTableUsesItsFirstIndexAtEachWrite() {
        val file = configureXMakeLua(
            """
            local body = {}
            option("empty", body)
            first()
            body = {showmenu = true}
            option("dictionary", body)
            second()
            body = {[1] = true, showmenu = true}
            option("array", body)
            third()
            """.trimIndent(),
        )
        val names = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
        fun view(name: String) = LookupContext.forIdentifier(names.single { it.name == name })
        assertEquals(ApiLookupView.DESCRIPTION_GLOBAL_ROOT, view("first"))
        assertEquals(ApiLookupView.DESCRIPTION_GLOBAL_ROOT, view("second"))
        assertEquals(ConfigurationScopeKind.OPTION, view("third").commonDescriptionApiScopeKind)
    }

    fun testUnknownNamedBodyDoesNotProveThatTheOptionStaysOpen() {
        val call = identifierAtCaret("local body = get_body()\noption('f', body)\nset_ki<caret>nd('binary')")
        assertEquals(
            setOf(ExecutionScope.Description(), ExecutionScope.Configuration(setOf(ConfigurationScopeKind.OPTION))),
            LookupContext.forIdentifier(call).possibleScopes.toSet(),
        )
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
    }

    private fun checkSetKind(inBuiltinOption: Boolean) {
        val call = identifierAtCaret()
        val scopes = LookupContext.forIdentifier(call).possibleScopes
        val diagnostics = requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics
        val report = "set_kind scopes=$scopes, diagnostics=$diagnostics"
        val expected = if (inBuiltinOption) {
            ExecutionScope.Configuration(setOf(ConfigurationScopeKind.OPTION))
        } else {
            ExecutionScope.Description()
        }
        assertEquals(report, listOf(expected), scopes)
        if (inBuiltinOption) {
            assertTrue(report, diagnostics.any {
                it.kind == XMakeDiagnosticKind.VALIDATION_ERROR && it.message.contains("not available")
            })
        } else {
            assertTrue(report, diagnostics.isEmpty())
        }
    }
}
