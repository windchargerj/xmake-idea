package io.xmake.lang.xmake.analysis.script.imports

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.imports.lookup.toImportBindings
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ModuleImportParseException
import io.xmake.lang.xmake.script.modules.ModuleImportSpec

/**
 * Plugin-local parsing of `import()` calls into the repository's
 * [io.xmake.lang.xmake.script.modules.ModuleImportSpec] model.
 *
 * The exact mapping to declaration-captured aliases and visible binding names
 * combined flag handling is an IDE contract, not a direct xmake-spec assertion.
 */
class PsiScriptImportCallParserTest : XMakeTestCase() {

    fun testResolvesLocalVariableAliasFromMatchingAssignmentSlot() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local a, j = 1, import("core.base.json")
                end)
            target_end()
            """.trimIndent()
        )

        val spec = parseImportSpec("core.base.json")
        val declaration = parseImportDeclaration()
        val importBinding = declaration.moduleImportBinding()

        assertEquals("core.base.json", spec.modulePath.value)
        assertEquals("j", declaration.returnCaptureName)
        assertEquals("json", importBinding.bindingName)
    }

    fun testResolvesConfiguredAliasAsVisibleName() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "js"})
                end)
            target_end()
            """.trimIndent()
        )

        val spec = parseImportSpec("core.base.json")
        val declaration = parseImportDeclaration()
        val importBinding = declaration.moduleImportBinding()

        assertEquals("js", spec.configuredAlias)
        assertEquals("js", importBinding.bindingName)
        assertNull(declaration.returnCaptureName)
    }

    fun testResolvesAnonymousInheritAndTryFlags() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true, anonymous = true, try = true})
                end)
            target_end()
            """.trimIndent()
        )

        val spec = parseImportSpec("core.base.json")
        val importBinding = parseImportDeclaration().moduleImportBinding()

        assertImportSpecFlags(
            spec,
            inherit = true,
            anonymous = true,
            tryImport = true
        )
        assertNull(importBinding.bindingName)
    }

    fun testBindsInheritedImportsAsSuper() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true, alias = "js"})
                end)
            target_end()
            """.trimIndent()
        )

        val inheritedSpec = parseImportSpec("core.base.json")
        val inheritedImportBinding = parseImportDeclaration().moduleImportBinding()

        assertEquals("js", inheritedSpec.configuredAlias)
        assertModuleBinding(
            inheritedImportBinding,
            "_super"
        )

        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    inherit("core.base.json")
                end)
            target_end()
            """.trimIndent()
        )

        val shorthandSpec = parseImportSpec("core.base.json")
        val shorthandImportBinding = parseImportDeclaration().moduleImportBinding()

        assertEquals("core.base.json", shorthandSpec.modulePath.value)
        assertImportSpecFlags(shorthandSpec, inherit = true)
        assertModuleBinding(
            shorthandImportBinding,
            "_super"
        )
    }

    fun testResolvesRootDirAndNoLocalConfiguration() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("hello3", {rootdir = "modules", nolocal = true})
                end)
            target_end()
            """.trimIndent()
        )

        val call = importCall("hello3")
        val spec = parseImportSpec("hello3")

        assertEquals("hello3", spec.modulePath.value)
        assertEquals("modules", spec.rootDir)
        assertImportSpecFlags(spec, noLocal = true)
        assertEquals("modules", PsiScriptImportCallParser.resolveRootDir(call))
        assertTrue(PsiScriptImportCallParser.resolveNoLocal(call))
    }

    fun testIgnoresDynamicAliasAndRootDirOptionValues() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local prefix = ""
                    import("core.base.json", {alias = prefix .. "js", rootdir = prefix .. "modules"})
                end)
            target_end()
            """.trimIndent()
        )

        val spec = parseImportSpec("core.base.json")

        assertNull(spec.configuredAlias)
        assertNull(spec.rootDir)
    }

    fun testParsesEveryOptionOfAStaticTable() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {
                        alias = "",
                        rootdir = nil,
                        anonymous = false,
                        inherit = true,
                        try = "",
                        always_build = true,
                        nolocal = false
                    })
                end)
            target_end()
            """.trimIndent()
        )

        val spec = PsiScriptImportCallParser.parse(importCall("core.base.json")).getOrThrow()

        assertNull(spec.configuredAlias)
        assertNull(spec.rootDir)
        assertFalse(spec.tryImport)
        assertTrue(spec.inheritsApis)
    }

    fun testDynamicOptionValueReadsAsFalse() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local flag = true
                    import("core.base.json", {inherit = flag, anonymous = true})
                end)
            target_end()
            """.trimIndent()
        )

        val spec = PsiScriptImportCallParser.parse(importCall("core.base.json")).getOrThrow()

        assertFalse(spec.inheritsApis)
        assertTrue(spec.anonymous)
    }

    fun testInheritCallForcesInheritanceOverAVariableOptionsTable() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local options = {inherit = false, anonymous = true}
                    inherit("core.base.json", options)
                end)
            target_end()
            """.trimIndent()
        )

        val spec = PsiScriptImportCallParser.parse(importCall("core.base.json")).getOrThrow()

        assertTrue(spec.inheritsApis)
        assertFalse(spec.anonymous)
    }

    fun testInheritCallForcesStaticFalseAndDynamicInheritOptions() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local flag = false
                    inherit("static.false", {inherit = false})
                    inherit("dynamic.flag", {inherit = flag})
                end)
            target_end()
            """.trimIndent()
        )

        listOf("static.false", "dynamic.flag").forEach { modulePath ->
            assertTrue(PsiScriptImportCallParser.parse(importCall(modulePath)).getOrThrow().inheritsApis)
        }
    }

    fun testDuplicateKeysUseTheLastWrite() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {
                        inherit = true,
                        ["inherit"] = false,
                        alias = "first",
                        alias = "last"
                    })
                end)
            target_end()
            """.trimIndent()
        )

        val spec = PsiScriptImportCallParser.parse(importCall("core.base.json")).getOrThrow()

        assertTrue(spec.inheritsApis)
        assertEquals("last", spec.configuredAlias)
    }

    fun testDynamicComputedKeyLeavesTheStaticKeys() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local key = "inherit"
                    import("core.base.json", {
                        inherit = true,
                        anonymous = true,
                        [key] = false,
                        anonymous = false
                    })
                end)
            target_end()
            """.trimIndent()
        )

        val spec = PsiScriptImportCallParser.parse(importCall("core.base.json")).getOrThrow()

        assertTrue(spec.inheritsApis)
        assertFalse(spec.anonymous)
    }

    fun testIgnoresNonTableOptionExpressionWithDescendantTable() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", ({
                        alias = "js",
                        rootdir = "modules",
                        inherit = true,
                        anonymous = true,
                        try = true,
                        always_build = true,
                        nolocal = true
                    }).options)
                end)
            target_end()
            """.trimIndent()
        )

        val spec = parseImportSpec("core.base.json")

        assertNull(spec.configuredAlias)
        assertNull(spec.rootDir)
        assertImportSpecFlags(
            spec,
            inherit = false,
            anonymous = false,
            tryImport = false,
            noLocal = false
        )
    }

    fun testAcceptsHyphenatedModulePathSegments() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("package.manager.kotlin-native.configurations")
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(
            "package.manager.kotlin-native.configurations",
            parseImportSpec().modulePath.value
        )
    }

    fun testAcceptsLeadingDotRelativeModulePaths() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import(".sibling")
                    inherit("..parent.mod")
                end)
            target_end()
            """.trimIndent()
        )

        val modulePaths = importCalls()
            .asSequence()
            .map { PsiScriptImportCallParser.parse(it).getOrThrow().modulePath.value }
            .toList()

        assertEquals(listOf(".sibling", "..parent.mod"), modulePaths)
    }

    fun testRejectsInvalidModulePathArguments() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local prefix = "core."
                    local variable = "core.base.json"
                    import(prefix .. "x")
                    import({"x"})
                    import(variable)
                end)
            target_end()
            """.trimIndent()
        )

        val results = importCalls()
            .asSequence()
            .map { PsiScriptImportCallParser.parse(it) }
            .toList()

        assertEquals(3, results.size)
        assertTrue(results.all { it.isFailure })
        assertTrue(results.all { it.exceptionOrNull() is ModuleImportParseException })

        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("")
                end)
            target_end()
            """.trimIndent()
        )

        assertTrue(PsiScriptImportCallParser.parse(importCall()).isFailure)
    }

    fun testLocalDeclarationsShadowImportLikeCallsInSameScope() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local function import()
                    end
                    import("core.base.json")
                end)
            target_end()
            """.trimIndent()
        )

        assertTrue(importCalls().isEmpty())

        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local import = function()
                    end
                    import("core.base.json")
                end)
            target_end()
            """.trimIndent()
        )

        assertTrue(importCalls().isEmpty())

        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local function inherit()
                    end
                    inherit("core.base.json")
                end)
            target_end()
            """.trimIndent()
        )

        assertTrue(importCalls().isEmpty())

    }

    fun testOuterLocalShadowsNestedImportCall() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local import = function()
                    end
                    if true then
                        import("core.base.json")
                    end
                end)
            target_end()
            """.trimIndent()
        )

        assertTrue(importCalls().isEmpty())
    }

    fun testInnerLocalDoesNotShadowOuterSubsequentImportCall() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    if true then
                        local import = function()
                        end
                    end
                    import("core.base.json")
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(listOf("core.base.json"), parsedImportModulePaths())
    }

    fun testLaterLocalFunctionDoesNotShadowEarlierImportCall() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    local function import()
                    end
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(listOf("core.base.json"), parsedImportModulePaths())
    }

    fun testMemberAndChainedCallsAreNotImportCalls() {
        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import.helper("core.base.json")
                    import("core.base.option").helper()
                end)
            target_end()
            """.trimIndent()
        )

        assertTrue(importCalls().isEmpty())
    }

    private fun importCalls(root: PsiElement = myFixture.file): List<LuaFunctionCall> =
        PsiTreeUtil.findChildrenOfType(root, LuaFunctionCall::class.java)
            .filter(PsiScriptImportCallParser::isImportCall)

    private fun parsedImportModulePaths(): List<String> =
        importCalls()
            .map { PsiScriptImportCallParser.parse(it).getOrThrow().modulePath.value }

    private fun importCall(moduleText: String? = null): LuaFunctionCall =
        importCalls().first { moduleText == null || it.text.contains(moduleText) }

    private fun parseImportSpec(moduleText: String? = null): ModuleImportSpec =
        PsiScriptImportCallParser.parse(importCall(moduleText)).getOrThrow()

    private fun parseImportDeclaration(moduleText: String = "core.base.json"): PsiModuleImport =
        PsiScriptImportCallParser.parseDeclaration(importCall(moduleText)).getOrThrow()

    private fun PsiImport.moduleImportBinding(): ImportBinding =
        toImportBindings().first { !it.isReturnCapture }

    private fun assertImportSpecFlags(
        spec: ModuleImportSpec,
        inherit: Boolean? = null,
        anonymous: Boolean? = null,
        tryImport: Boolean? = null,
        noLocal: Boolean? = null,
    ) {
        inherit?.let { assertEquals(it, spec.inheritsApis) }
        anonymous?.let { assertEquals(it, spec.anonymous) }
        tryImport?.let { assertEquals(it, spec.tryImport) }
        noLocal?.let { assertEquals(it, spec.noLocal) }
    }

    private fun assertModuleBinding(binding: ImportBinding, bindingName: String?) {
        assertEquals(bindingName, binding.bindingName)
    }
}
