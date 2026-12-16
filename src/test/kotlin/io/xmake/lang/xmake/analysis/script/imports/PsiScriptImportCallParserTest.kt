package io.xmake.lang.xmake.analysis.script.imports

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.test.dsl.IdeCodeBuilder
import io.xmake.lang.xmake.analysis.imports.lookup.bindingsInScope
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ModuleImportParseException
import io.xmake.lang.xmake.script.modules.ModuleImportSpec
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Plugin-local parsing of `import()` calls into the repository's
 * [io.xmake.lang.xmake.script.modules.ModuleImportSpec] model.
 *
 * The exact mapping to declaration-captured aliases and visible binding names
 * combined flag handling is an IDE contract, not a direct xmake-spec assertion.
 */
class PsiScriptImportCallParserTest : XMakeTestCase() {

    fun testResolvesLocalVariableAliasFromMatchingAssignmentSlot() {
        configureHook("""local a, j = 1, import("core.base.json")""")

        val declaration = parseImportDeclaration()
        val spec = declaration.spec
        val importBinding = declaration.moduleImportBinding()

        assertEquals("core.base.json", spec.modulePath.value)
        assertEquals("j", declaration.assignmentName)
        assertEquals("json", importBinding.bindingName)
    }

    fun testResolvesConfiguredAliasAsVisibleName() {
        configureHook("""import("core.base.json", {alias = "js"})""")

        val declaration = parseImportDeclaration()
        val spec = declaration.spec
        val importBinding = declaration.moduleImportBinding()

        assertEquals("js", spec.configuredAlias)
        assertEquals("js", importBinding.bindingName)
        assertNull(declaration.assignmentName)
    }

    fun testResolvesAnonymousInheritAndTryFlags() {
        configureHook("""import("core.base.json", {inherit = true, anonymous = true, try = true})""")

        val declaration = parseImportDeclaration()
        val spec = declaration.spec
        val importBinding = declaration.moduleImportBinding()

        assertEquals(
            ModuleImportSpec(ModulePath("core.base.json"), anonymous = true, inheritsApis = true, tryImport = true),
            spec,
        )
        assertNull(importBinding.bindingName)
    }

    fun testBindsInheritedImportsAsSuper() {
        configureHook("""import("core.base.json", {inherit = true, alias = "js"})""")

        val inherited = parseImportDeclaration()
        val inheritedSpec = inherited.spec

        assertEquals("js", inheritedSpec.configuredAlias)
        assertEquals("_super", inherited.moduleImportBinding().bindingName)

        configureHook("""inherit("core.base.json")""")

        val shorthand = parseImportDeclaration()
        val shorthandSpec = shorthand.spec

        assertEquals("core.base.json", shorthandSpec.modulePath.value)
        assertTrue(shorthandSpec.inheritsApis)
        assertEquals("_super", shorthand.moduleImportBinding().bindingName)
    }

    fun testResolvesRootDirAndNoLocalConfiguration() {
        configureHook("""import("hello3", {rootdir = "modules", nolocal = true})""")

        val call = importCalls().single()
        val spec = PsiScriptImportCallParser.parse(call).getOrThrow()

        assertEquals("hello3", spec.modulePath.value)
        assertEquals("modules", spec.rootDir)
        assertTrue(spec.noLocal)
        assertEquals("modules", PsiScriptImportCallParser.resolveRootDir(call))
        assertTrue(PsiScriptImportCallParser.resolveNoLocal(call))
    }

    fun testIgnoresDynamicAliasAndRootDirOptionValues() {
        configureHook(
            """
            local prefix = ""
            import("core.base.json", {alias = prefix .. "js", rootdir = prefix .. "modules"})
            """
        )

        val spec = parseImportSpec()

        assertNull(spec.configuredAlias)
        assertNull(spec.rootDir)
    }

    fun testParsesEveryOptionOfAStaticTable() {
        configureHook(
            """
            import("core.base.json", {
                alias = "",
                rootdir = nil,
                anonymous = false,
                inherit = true,
                try = "",
                always_build = true,
                nolocal = false
            })
            """
        )

        val spec = parseImportSpec()

        assertEquals(ModuleImportSpec(ModulePath("core.base.json"), inheritsApis = true), spec)
    }

    fun testDynamicOptionValueReadsAsFalse() {
        configureHook(
            """
            local flag = true
            import("core.base.json", {inherit = flag, anonymous = true})
            """
        )

        val spec = parseImportSpec()

        assertFalse(spec.inheritsApis)
        assertTrue(spec.anonymous)
    }

    fun testInheritCallForcesInheritanceOverAVariableOptionsTable() {
        configureHook(
            """
            local options = {inherit = false, anonymous = true}
            inherit("core.base.json", options)
            """
        )

        val spec = parseImportSpec()

        assertTrue(spec.inheritsApis)
        assertFalse(spec.anonymous)
    }

    fun testInheritCallForcesStaticFalseAndDynamicInheritOptions() {
        configureHook(
            """
            local flag = false
            inherit("static.false", {inherit = false})
            inherit("dynamic.flag", {inherit = flag})
            """
        )

        val specs = importCalls().map { PsiScriptImportCallParser.parse(it).getOrThrow() }
        assertEquals(listOf("static.false", "dynamic.flag"), specs.map { it.modulePath.value })
        assertTrue(specs.all { it.inheritsApis })
    }

    fun testDuplicateKeysUseTheLastWrite() {
        configureHook(
            """
            import("core.base.json", {
                inherit = true,
                ["inherit"] = false,
                alias = "first",
                alias = "last"
            })
            """
        )

        val spec = parseImportSpec()

        assertTrue(spec.inheritsApis)
        assertEquals("last", spec.configuredAlias)
    }

    fun testDynamicComputedKeyLeavesTheStaticKeys() {
        configureHook(
            """
            local key = "inherit"
            import("core.base.json", {
                inherit = true,
                anonymous = true,
                [key] = false,
                anonymous = false
            })
            """
        )

        val spec = parseImportSpec()

        assertTrue(spec.inheritsApis)
        assertFalse(spec.anonymous)
    }

    fun testIgnoresNonTableOptionExpressionWithDescendantTable() {
        configureHook(
            """
            import("core.base.json", ({
                alias = "js",
                rootdir = "modules",
                inherit = true,
                anonymous = true,
                try = true,
                always_build = true,
                nolocal = true
            }).options)
            """
        )

        val spec = parseImportSpec()

        assertEquals(ModuleImportSpec(ModulePath("core.base.json")), spec)
    }

    fun testAcceptsHyphenatedModulePathSegments() {
        configureHook("""import("package.manager.kotlin-native.configurations")""")

        assertEquals(
            "package.manager.kotlin-native.configurations",
            parseImportSpec().modulePath.value
        )
    }

    fun testAcceptsLeadingDotRelativeModulePaths() {
        configureHook(
            """
            import(".sibling")
            inherit("..parent.mod")
            """
        )

        assertEquals(listOf(".sibling", "..parent.mod"), parsedImportModulePaths())
    }

    fun testRejectsInvalidModulePathArguments() {
        configureHook(
            """
            local prefix = "core."
            local variable = "core.base.json"
            import(prefix .. "x")
            import({"x"})
            import(variable)
            import()
            import("")
            import("   ")
            """
        )
        val invalid = importCalls()
        assertEquals(6, invalid.size)
        invalid.forEach { call ->
            val result = PsiScriptImportCallParser.parse(call)
            assertTrue(call.text, result.exceptionOrNull() is ModuleImportParseException)
        }
    }

    fun testLocalDeclarationsShadowImportLikeCallsInSameScope() {
        configureHook(
            """
            local function import()
            end
            import("core.base.json")
            """
        )

        assertTrue(importCalls().isEmpty())

        configureHook(
            """
            local import = function()
            end
            import("core.base.json")
            """
        )

        assertTrue(importCalls().isEmpty())

        configureHook(
            """
            local function inherit()
            end
            inherit("core.base.json")
            """
        )

        assertTrue(importCalls().isEmpty())
    }

    fun testOuterLocalShadowsNestedImportCall() {
        configureHook(
            """
            local import = function()
            end
            if true then
                import("core.base.json")
            end
            """
        )

        assertTrue(importCalls().isEmpty())
    }

    fun testInnerLocalDoesNotShadowOuterSubsequentImportCall() {
        configureHook(
            """
            if true then
                local import = function()
                end
            end
            import("core.base.json")
            """
        )

        assertEquals(listOf("core.base.json"), parsedImportModulePaths())
    }

    fun testLaterLocalFunctionDoesNotShadowEarlierImportCall() {
        configureHook(
            """
            import("core.base.json")
            local function import()
            end
            """
        )

        assertEquals(listOf("core.base.json"), parsedImportModulePaths())
    }

    fun testMemberAndChainedCallsAreNotImportCalls() {
        configureHook(
            """
            import.helper("core.base.json")
            import("core.base.option").helper()
            """
        )

        assertTrue(importCalls().isEmpty())
    }

    private fun configureHook(body: String) {
        configureXMakeLua(IdeCodeBuilder().targetHook(body = body))
    }

    private fun importCalls(): List<LuaFunctionCall> =
        PsiTreeUtil.findChildrenOfType(myFixture.file, LuaFunctionCall::class.java)
            .filter(PsiScriptImportCallParser::isImportCall)

    private fun parsedImportModulePaths(): List<String> =
        importCalls()
            .map { PsiScriptImportCallParser.parse(it).getOrThrow().modulePath.value }

    private fun parseImportSpec(): ModuleImportSpec =
        PsiScriptImportCallParser.parse(importCalls().single()).getOrThrow()

    private fun parseImportDeclaration(): PsiModuleImport {
        val call = importCalls().single()
        val declaration = PsiScriptImportCallParser.parseDeclaration(call).getOrThrow()
        assertEquals(PsiScriptImportCallParser.parse(call).getOrThrow(), declaration.spec)
        assertSame(call, declaration.importCall)
        return declaration
    }

    private fun PsiImport.moduleImportBinding(): ImportBinding =
        bindingsInScope().single { !it.isReturnCapture }
}
