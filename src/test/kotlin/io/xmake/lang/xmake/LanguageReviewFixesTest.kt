package io.xmake.lang.xmake

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification.INSTANCE_METHOD
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification.MODULE_CALL
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.analysis.context.domainStateAt
import io.xmake.lang.xmake.analysis.context.xmakeScopes
import io.xmake.lang.xmake.analysis.context.XMakeCallbackRole
import io.xmake.lang.xmake.analysis.context.XMakeCallbackRoles
import io.xmake.lang.xmake.analysis.description.project.DescriptionFiles
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.query.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.query.reference.ReferenceTarget
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceQuery
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.ide.leavesScopeOpen
import io.xmake.lang.xmake.ide.navigation.structure.XMakeDomainStructureViewElement
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.instances.InstanceType
import org.junit.Assert.assertNotEquals

class LanguageReviewFixesTest : XMakeTestCase() {

    fun testMutualLocalFunctionsConvergeIndependentlyOfCallOrder() {
        val file = configureXMakeLua(
            """
            local function a(n)
                local function b()
                    if n > 0 then a(n-1) end
                end
                b()
                on_load(b)
            end
            target("demo")
            a(0)
            """.trimIndent()
        )

        val regions = file.xmakeScopes().regions
        assertTrue(regions.isNotEmpty())
        val functionScopes = regions.filter { it.lookupView is ApiLookupView.Callers }
        assertTrue("Expected a local function with calling scopes", functionScopes.isNotEmpty())
        assertTrue(
            "Mutual local functions must settle on both scopes",
            functionScopes.any { region ->
                region.lookupView.possibleScopes.map { it.domain }.toSet() == setOf(DomainKind.CONFIGURATION, DomainKind.SCRIPT)
            }
        )
    }

    fun testReorderingCallersDoesNotChangeThePrimaryScope() {
        val sharedFunction = """
            local function shared()
                add_deps("shared")
            end
            """.trimIndent()
        val target = """target("bar", function() shared() end)"""
        val option = """option("foo", function() shared() end)"""

        fun scopeOf(order: List<String>): List<Pair<DomainKind, String?>> {
            val file = configureXMakeLua(sharedFunction + "\n" + order.joinToString("\n"))
            val addDeps = file.identifiersNamed("add_deps").first()
            val context = LookupContext.forIdentifier(addDeps)
            return context.possibleScopes.map { it.domain to it.configurationType?.toDescriptionKeywordOrNull() }
        }

        val targetFirst = scopeOf(listOf(target, option))
        val optionFirst = scopeOf(listOf(option, target))
        assertEquals(listOf(DomainKind.CONFIGURATION, DomainKind.CONFIGURATION), targetFirst.map { it.first })
        assertEquals(targetFirst.toSet(), optionFirst.toSet())
        assertEquals(targetFirst.first().second, optionFirst.first().second)
    }

    fun testRenameKeepsSameNamedTargetsInDifferentNamespacesSeparate() {
        val scenario = code {
            """
            namespace("a")
                target("lib")
                target_end()
            namespace_end()
            namespace("b")
                target("lib")
                target_end()
                target("use")
                target_end()
                add_deps("l<caret>ib")
            namespace_end()
            """.trimIndent()
        }
        scenario.editor {
            renameAtCaret("base")
                .documentContains("""namespace("a")
    target("lib")""")
                .documentContains("""namespace("b")
    target("base")""")
                .documentContains("""add_deps("base")""")
        }
    }

    fun testReferenceInAMultiScopeLocalFunctionIsAmbiguousWhenTheScopesDisagree() {
        val file = configureXMakeLua(
            """
            local function shared()
                add_deps("shared")
            end
            target("shared", function() shared() end)
            option("shared", function() shared() end)
            """.trimIndent()
        )
        val dependency = referenceString(file, "shared")

        assertNull(XMakeDeclarations.navigationTarget(file.project, dependency))
    }

    fun testReferenceInAMultiScopeLocalFunctionResolvesWhenEveryScopeAgrees() {
        val file = configureXMakeLua(
            """
            local function shared()
                add_deps("lib")
            end
            target("lib")
            target_end()
            namespace("a")
                target("app", function() shared() end)
                target_end()
            namespace_end()
            namespace("b")
                target("app2", function() shared() end)
                target_end()
            namespace_end()
            """.trimIndent()
        )
        val dependency = referenceString(file, "lib")

        val resolved = XMakeDeclarations.navigationTarget(file.project, dependency)
        assertNotNull(resolved)
    }

    fun testScopeTableHooksRequireAKnownHookApiAndADirectFunctionValue() {
        val file = configureXMakeLua(
            """
            target("x", {foo = function(t) end})
            target("y", {on_load = wrap(function(t) end)})
            target("z", {on_load = function(t) end})
            """.trimIndent()
        )
        val bodies = PsiTreeUtil.findChildrenOfType(file, LuaFunctionBody::class.java).toList()

        assertEquals(3, bodies.size)
        assertTrue(XMakeCallbackRoles.of(bodies[0], emptyList()) is XMakeCallbackRole.PlainFunction)
        assertTrue(XMakeCallbackRoles.of(bodies[1], emptyList()) is XMakeCallbackRole.PlainFunction)
        val hook = XMakeCallbackRoles.of(bodies[2], emptyList()) as? XMakeCallbackRole.ScriptHook
        assertNotNull(hook)
        assertEquals("on_load", hook?.hookName)
    }

    private fun XMakeFile.identifiersNamed(name: String): List<LuaIdentifier> =
        PsiTreeUtil.findChildrenOfType(this, LuaIdentifier::class.java).filter { it.text == name }

    private fun referenceString(file: XMakeFile, name: String): LuaString {
        val call = file.identifiersNamed("add_deps").first().parent
        return PsiTreeUtil.findChildrenOfType(call, LuaString::class.java).first { it.text == "\"$name\"" }
    }

    fun testReferenceResolvesToTheTargetInTheCurrentNamespace() {
        val file = configureXMakeLua(
            """
            namespace("a")
                target("lib")
                target_end()
            namespace_end()
            namespace("b")
                target("lib")
                target_end()
                target("use")
                target_end()
                add_deps("lib")
            namespace_end()
            """.trimIndent()
        )
        val dependency = referenceString(file, "lib")
        val resolved = XMakeDeclarations.navigationTarget(file.project, dependency)
        assertNotNull(resolved)
        assertTrue(resolved!!.textRange.startOffset > file.text.indexOf("namespace(\"b\")"))
    }

    fun testDynamicTargetNameDoesNotDeclareAConfigurationTableValue() {
        val file = configureXMakeLua(
            """
            local n = "project"
            target(n, { kind = "static" })
            target("use")
            add_deps("static")
            """.trimIndent()
        )

        assertEquals(listOf("use"), XMakeDeclarations.shortNames(file, "target"))
        val dependency = referenceString(file, "static")
        assertNull(XMakeDeclarations.navigationTarget(file.project, dependency))
    }

    fun testStructureTreeDoesNotListATargetUnderItself() {
        val file = configureXMakeLua(
            """
            namespace("a")
                target("lib")
                target("use")
                namespace_end()
            """.trimIndent()
        )
        val root = XMakeDomainStructureViewElement(file)
        val namespace = root.children.filterIsInstance<XMakeDomainStructureViewElement>().single()
        val targets = namespace.children.filterIsInstance<XMakeDomainStructureViewElement>()
        assertEquals(2, targets.size)
        targets.forEach { target ->
            assertFalse(
                "A target must not be its own child",
                target.children.any { (it as? XMakeDomainStructureViewElement)?.getValue() === target.getValue() },
            )
            assertEquals(0, target.children.size)
        }
    }

    fun testRepeatUntilConditionSeesTheBlockLocal() {
        val identifier = identifierAtCaret(
            """
            repeat
                local done = true
            until <caret>done
            """.trimIndent()
        )
        val declaration = LuaNameVisibility.resolveBinding(identifier)
        assertNotNull(declaration)
        assertEquals("done", declaration?.text)
        assertTrue(declaration!!.textOffset < identifier.textOffset)
    }

    fun testLocalNameFromRepeatBlockIsNotVisibleOutside() {
        val file = configureXMakeLua(
            """
            repeat
                local done = true
            until done
            print(done)
            """.trimIndent()
        )
        val outer = file.identifiersNamed("done").last()
        assertNull(LuaNameVisibility.resolveBinding(outer))
    }

    fun testLabelsInInnerBlocksAreNotOfferedToAnOuterGoto() {
        val identifier = identifierAtCaret(
            """
            do ::inner:: end
            local function h() ::hidden:: end
            goto <caret>inner
            """.trimIndent()
        )
        assertTrue(LuaLabelVisibility.visibleLabelNames(identifier).isEmpty())
        assertNull(LuaLabelVisibility.resolveLabelReference(identifier))
    }

    fun testOptionRootMismatchedEndAndFalseBody() {
        val file = configureXMakeLua(
            """
            option()
            set_showmenu(true)
            target_end()
            set_kind("binary")
            option("fast", false)
            set_showmenu(true)
            option_end()
            """.trimIndent()
        )
        val identifiers = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).toList()
        val setShowmenus = identifiers.filter { it.text == "set_showmenu" }
        val setKind = identifiers.single { it.text == "set_kind" }
        val optionRoot = identifiers.first { it.text == "option" }.domainState()
        val targetEnd = identifiers.single { it.text == "target_end" }
        val optionEnd = identifiers.single { it.text == "option_end" }

        assertTrue(optionRoot.issues.toString(), optionRoot.issues.isEmpty())
        assertEquals(DomainEvidenceSource.PARSED, optionRoot.evidenceSource)
        assertEquals(ConfigurationDomainType.OPTION, optionRoot.configurationType)
        assertEquals(2, setShowmenus.size)
        for (call in setShowmenus) {
            val state = call.domainState()
            assertEquals(DomainKind.CONFIGURATION, state.domain)
            assertEquals(ConfigurationDomainType.OPTION, state.configurationType)
        }
        assertTrue(targetEnd.domainState().issues.single().message.contains("Unmatched 'target_end'"))
        assertEquals(DomainKind.DESCRIPTION, setKind.domainState().domain)
        assertTrue(optionEnd.domainState().issues.isEmpty())
    }

    fun testTableBodyClosesItsScopeOnTheSameLine() {
        val file = configureXMakeLua(
            """
            option("fast", {showmenu = true})
            print("x")
            """.trimIndent()
        )
        val statement = PsiTreeUtil.findChildOfType(file, LuaStatement::class.java)!!
        assertFalse(statement.leavesScopeOpen())
        assertEquals(DomainKind.DESCRIPTION, file.domainStateAt(file.text.indexOf("print")).domain)
    }

    fun testTableHookReceivesTheSameTargetReceiverAsADirectHook() {
        val file = configureXMakeLua(
            """
            target("tablehook", {kind = "phony", on_load = function(t) print(t:name()) end})
            target("direct")
            on_load(function(t) print(t:name()) end)
            """.trimIndent()
        )
        val parameters = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .filter { it.text == "t" && LuaIdentifierRoles.isParameter(it) }
            .toList()
        assertEquals(2, parameters.size)
        parameters.forEach { parameter ->
            val context = LookupContext.forIdentifier(parameter)
            assertEquals(XMakeType.Instance(InstanceType("target")), IdentifierTypeInference.inferType(parameter, context))
        }
        val names = file.identifiersNamed("name")
        assertEquals(2, names.size)
        names.forEach { name ->
            assertEquals(INSTANCE_METHOD, IdentifierSemanticQuery.view(name)?.classification)
            assertTrue(IdentifierSemanticQuery.view(name)?.diagnostics.orEmpty().isEmpty())
        }
    }

    fun testShadowedOnLoadDoesNotGiveItsParameterTheHookType() {
        val file = configureXMakeLua(
            """
            local function on_load(fn) fn({}) end
            target("t")
            on_load(function(t) print(t:name()) end)
            """.trimIndent()
        )
        val parameter = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .single { it.text == "t" && LuaIdentifierRoles.isParameter(it) }
        val name = file.identifiersNamed("name").single()
        val context = LookupContext.forIdentifier(parameter)
        assertNull(IdentifierTypeInference.inferType(parameter, context))
        assertTrue(IdentifierSemanticQuery.view(name)?.diagnostics.orEmpty().isEmpty())
    }

    fun testImportUsedAsAValueIsAResolvedBindingWithoutAnUnresolvedDiagnostic() {
        val file = configureXMakeLua(
            """
            target("demo")
            on_load(function(t) print(t:name(), type(import)) end)
            """.trimIndent()
        )
        val importName = file.identifiersNamed("import").single()
        assertNotNull(IdentifierReferenceQuery.semantics(importName).target)
        assertTrue(IdentifierSemanticQuery.view(importName)?.diagnostics.orEmpty().isEmpty())
    }

    fun testSameFileGlobalsDoNotCrossTheScriptEnvironmentBoundary() {
        val file = configureXMakeLua(
            """
            myFlag = "global"
            local myLocal = "local"
            function myGlobalFunction() return 42 end
            target("demo")
            on_load(function(t) print(myFlag, myLocal, type(myGlobalFunction)) end)
            """.trimIndent()
        )
        val identifiers = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).toList()
        val flag = identifiers.last { it.text == "myFlag" }
        val local = identifiers.last { it.text == "myLocal" }
        val function = identifiers.last { it.text == "myGlobalFunction" }

        assertTrue(IdentifierSemanticQuery.view(flag)?.diagnostics.orEmpty().any { it.message.contains("Unresolved variable 'myFlag'") })
        assertTrue(IdentifierSemanticQuery.view(local)?.diagnostics.orEmpty().isEmpty())
        assertNotNull(IdentifierReferenceQuery.semantics(local).target)
        assertTrue(
            IdentifierSemanticQuery.view(function)?.diagnostics.orEmpty().any {
                it.message.contains("Unresolved variable 'myGlobalFunction'")
            }
        )
    }

    fun testSameNameImportsInDifferentScriptsResolveToTheirOwnModule() {
        myFixture.addFileToProject("alpha/m.lua", "function ping() end")
        myFixture.addFileToProject("beta/m.lua", "function pong() end")
        val file = configureXMakeLua(
            """
            target("t")
            on_load(function()
                import("m", {rootdir = "alpha"})
                m.ping()
                m.pong()
            end)
            after_load(function()
                import("m", {rootdir = "beta"})
                m.pong()
            end)
            """.trimIndent()
        )
        val identifiers = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).toList()
        val pings = identifiers.filter { it.text == "ping" }
        val pongs = identifiers.filter { it.text == "pong" }
        assertEquals(1, pings.size)
        assertEquals(2, pongs.size)

        val (alphaPong, betaPong) = pongs
        val pingDeclaration = IdentifierReferenceQuery.semantics(pings.single()).target
        assertNotNull(pingDeclaration as? ReferenceTarget.Api)

        assertNull(IdentifierReferenceQuery.semantics(alphaPong).target)
        assertNotEquals(MODULE_CALL, IdentifierSemanticQuery.view(alphaPong)?.classification)

        val pongDeclaration = IdentifierReferenceQuery.semantics(betaPong).target
        assertNotNull(pongDeclaration as? ReferenceTarget.Api)
        assertEquals(MODULE_CALL, IdentifierSemanticQuery.view(betaPong)?.classification)
    }

    fun testShadowedLocalReturnCaptureDoesNotResolveToTheOuterModule() {
        myFixture.addFileToProject("api.lua", "function ping() end")
        val file = configureXMakeLua(
            """
            target("t")
            on_load(function()
                local m = import("api", {anonymous = true})
                m.ping()
                do
                    local m = {}
                    m.ping()
                end
            end)
            """.trimIndent()
        )
        val pings = file.identifiersNamed("ping")
        assertEquals(2, pings.size)
        val (outerCall, shadowedCall) = pings
        val outer = IdentifierReferenceQuery.semantics(outerCall).target as? ReferenceTarget.Api
        assertNotNull(outer)
        assertNull(IdentifierReferenceQuery.semantics(shadowedCall).target)
    }

    fun testColonOnAModuleIsNotAConfirmedModuleCallInReferenceOrHighlight() {
        val file = configureXMakeLua(
            """
            print(os.projectdir())
            print(os:projectdir())
            """.trimIndent()
        )
        val calls = file.identifiersNamed("projectdir")
        assertEquals(2, calls.size)
        val (dotCall, colonCall) = calls
        assertNotNull(IdentifierReferenceQuery.semantics(dotCall).target)
        assertEquals(MODULE_CALL, IdentifierSemanticQuery.view(dotCall)?.classification)
        assertNull(IdentifierReferenceQuery.semantics(colonCall).target)
        assertNull(IdentifierSemanticQuery.view(colonCall)?.classification)
    }

    fun testIncludesFollowStraightLineLoadOrderAndSkipAProvablyUnusedBranch() {
        myFixture.addFileToProject("first/xmake.lua", "function helper() return 1 end")
        myFixture.addFileToProject("last/xmake.lua", "function helper() return 2 end")
        myFixture.addFileToProject("skip/xmake.lua", "target(\"ghost\")")
        val file = configureXMakeLua(
            """
            includes("first")
            includes("last")
            if false then includes("skip") end
            helper()
            """.trimIndent()
        )
        val helper = file.identifiersNamed("helper").first()
        val declaration = DescriptionFiles.globalDeclarationBefore(helper, "helper")
        assertTrue(
            "Expected helper from last/xmake.lua, got ${declaration?.containingFile?.virtualFile?.path}",
            declaration?.containingFile?.virtualFile?.path?.endsWith("last/xmake.lua") == true,
        )
        assertFalse(XMakeDeclarations.shortNames(file, "target").contains("ghost"))
    }
}
