package io.xmake.lang.xmake.analysis.scopes

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.parseXMakeLua
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.names.luaEnvironment
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

class CallingEnvironmentTest : XMakeTestCase() {

    fun testEachInvocationEvaluatesArgumentsInItsOwnScopeWhileTheEditorSeesBothCallers() {
        val file = configureXMakeLua(
            """
            local function configure()
                option(feature_name(), function()
                    set_showmenu(true)
                end)
            end
            target("app")
            configure()
            rule("custom")
            configure()
            """.trimIndent(),
        )
        val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
        val argument = calls.single { it.calleeName == "feature_name" }
        val callback = calls.single { it.calleeName == "set_showmenu" }
        val body = requireNotNull(PsiTreeUtil.getParentOfType(argument, LuaBlock::class.java))
        val bindings = file.descriptionBindings()
        val target = ApiLookupView.configuration(ConfigurationScopeKind.TARGET)
        val rule = ApiLookupView.configuration(ConfigurationScopeKind.RULE)
        val option = ApiLookupView.configuration(ConfigurationScopeKind.OPTION)

        for (entry in listOf(target, rule)) {
            val views = XMakePsiDomainInterpreter.projectExecution(body, bindings, entry)
            assertEquals(entry, views[argument])
            assertEquals(option, views[callback])
        }
        assertEquals(setOf(target.primary, rule.primary), LookupContext.at(argument).possibleScopes.toSet())

        // The file executes both calls to configure. Its body belongs to those invocations.
        val root = requireNotNull(PsiTreeUtil.findChildOfType(file, LuaBlock::class.java))
        val topLevel = XMakePsiDomainInterpreter.projectExecution(root, bindings, ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        assertEquals(2, topLevel.keys.count { it.calleeName == "configure" })
        assertFalse(argument in topLevel)
        assertFalse(callback in topLevel)
    }

    fun testReplacingTargetWithOptionSeparatesTheCalleeArgumentsAndBody() {
        val file = configureXMakeLua(
            """
            local function name()
                set_kind("binary")
                return "feature"
            end
            local function extra()
                set_kind("binary")
            end
            target("app")
            option(name(), function()
                set_kind("binary")
            end, extra())
            """.trimIndent(),
        )
        val names = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).sortedBy { it.textOffset }
        val entry = names.single { it.name == "option" }
        val target = ApiLookupView.configuration(ConfigurationScopeKind.TARGET)
        val option = ApiLookupView.configuration(ConfigurationScopeKind.OPTION)
        assertEquals(ApiLookupView.DESCRIPTION_GLOBAL_ROOT, LookupContext.forIdentifier(entry))
        assertEquals(option, LookupContext.at(entry))
        assertEquals(option, LookupContext.at(file, entry.textOffset))

        val (inName, inExtra, callback) = names.filter { it.name == "set_kind" }
        for (call in listOf(inName, inExtra)) {
            assertEquals(target.possibleScopes, LookupContext.forIdentifier(call).possibleScopes)
            assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
        }
        assertEquals(option, LookupContext.forIdentifier(callback))
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(callback)).diagnostics.any {
            it.kind == XMakeDiagnosticKind.VALIDATION_ERROR && it.message.contains("not available")
        })
        for (name in listOf("name", "extra")) {
            val argument = names.last { it.name == name }
            assertEquals(target, LookupContext.forIdentifier(argument))
            assertEquals(target, LookupContext.at(argument))
            assertEquals(target, LookupContext.at(file, argument.textOffset))
        }
    }

    fun testConditionalEntryKeepsTheEnclosingTargetForItsName() {
        val file = parseXMakeLua(
            """
            target("app")
            if enabled() then
                option("feature")
                set_showmenu(true)
            end
            """.trimIndent(),
        )
        val names = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
        val entry = names.single { it.name == "option" }
        val body = names.single { it.name == "set_showmenu" }
        assertEquals(ApiLookupView.configuration(ConfigurationScopeKind.TARGET), LookupContext.forIdentifier(entry))
        assertEquals(ApiLookupView.configuration(ConfigurationScopeKind.OPTION), LookupContext.forIdentifier(body))
    }

    fun testArgumentInAFunctionInheritsBothCallingPaths() {
        val call = identifierAtCaret(
            """
            local function name()
                set_ki<caret>nd("binary")
                return "feature"
            end
            local function configure()
                if enabled() then option("alternate") end
                target(name())
            end
            configure()
            """.trimIndent(),
        )
        val view = LookupContext.forIdentifier(call)
        assertEquals(
            setOf(ExecutionScope.Description(), ExecutionScope.Configuration(setOf(ConfigurationScopeKind.OPTION))),
            view.possibleScopes.toSet(),
        )
    }

    fun testCrossFileArgumentRunsBeforeEnteringTheNamespace() {
        val defs = myFixture.addFileToProject(
            "defs/xmake.lua",
            "function name() set_kind('binary') return 'nested' end",
        )
        configureXMakeLua("includes('defs')\ntarget('app')\nnamespace(name())")
        val call = PsiTreeUtil.findChildrenOfType(defs, LuaIdentifier::class.java).single { it.name == "set_kind" }
        assertEquals(ConfigurationScopeKind.TARGET, LookupContext.forIdentifier(call).commonDescriptionApiScopeKind)
    }

    fun testDirectHookStillRequiresAReceiverForInstanceMethods() {
        val call = identifierAtCaret(
            """
            target("demo")
            on_load(function (target)
                local value = na<caret>me()
            end)
            target_end()
            """.trimIndent()
        )
        val view = LookupContext.forIdentifier(call)
        assertEquals(ApiLookupView.SCRIPT_GLOBAL_ROOT, view)
        assertTrue(view.hasScriptScope)
        assertNull(view.luaEnvironment)
        assertNull(IdentifierResolution(call, view).resolve())
        val diagnostic = requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.single()
        assertEquals(XMakeDiagnosticKind.UNRESOLVED_FUNCTION, diagnostic.kind)
    }

    fun testScriptAndTargetCallersKeepBothEnvironments() {
        val call = identifierAtCaret(
            """
            local function shared()
                set_ki<caret>nd("binary")
            end
            target("demo")
            shared()
            on_load(shared)
            """.trimIndent()
        )
        val view = LookupContext.forIdentifier(call)
        assertTrue(view is ApiLookupView.Callers)
        assertEquals(ExecutionScope.Script(), view.primary)
        assertEquals(setOf(DomainKind.SCRIPT, DomainKind.CONFIGURATION), view.possibleScopes.map { it.domain }.toSet())
        assertTrue(view.hasScriptScope)
        assertNotNull(view.luaEnvironment)
        assertNull(view.commonDescriptionApiScopeKind)
        assertNotNull(IdentifierResolution(call, view).resolve())
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
    }

    fun testRecursiveFunctionKeepsItsSingleCallerDistinctFromDirectExecution() {
        val call = identifierAtCaret(
            """
            local function configure()
                set_ki<caret>nd("binary")
                configure()
            end
            target("demo")
            configure()
            """.trimIndent()
        )
        val target = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET))
        val view = LookupContext.forIdentifier(call)
        assertEquals(ApiLookupView.Callers(listOf(target)), view)
        assertEquals(view, LookupContext.at(call))
        assertEquals(view, call.domainState().lookupView)
    }

    fun testUnreachableCallerPropagatesUncertaintyEvenWithAnotherKnownCaller() {
        val call = identifierAtCaret(
            """
            local function shared()
                set_ki<caret>nd("binary")
            end
            local function unused()
                shared()
            end
            target("demo")
            shared()
            """.trimIndent()
        )
        val view = LookupContext.forIdentifier(call)
        assertEquals(ApiLookupView.UnknownCallers(ExecutionScope.Description()), view)
        assertTrue(view.possibleScopes.isEmpty())
        assertEquals(ApiLookupView.DESCRIPTION_GLOBAL_ROOT, view.forCompletion())
    }

    fun testUnknownCallersDoNotResolveAgainstTheDefinition() {
        val call = identifierAtCaret(
            """
            target("demo")
            local function unused()
                set_ki<caret>nd("binary")
            end
            """.trimIndent()
        )
        val view = LookupContext.forIdentifier(call)
        assertTrue(view is ApiLookupView.UnknownCallers)
        assertFalse(view.allScopes { it.isConfiguration })
        assertNull(view.commonDescriptionApiScopeKind)
        assertNull(IdentifierResolution(call, view).resolve())
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
        assertTrue(project.xmakeAnalysis.catalog.availableTopLevelCallables(view.forCompletion()).any { it.name == call.name })
    }

    fun testUnknownCallersStillGetArgumentValuesAtTheDefinition() {
        code {
            """
            target("demo")
            local function unused()
                set_kind("<caret>")
            end
            """.trimIndent()
        }.completion {
            shows("binary", "static", "shared", "phony")
        }
    }
}
