package io.xmake.lang.xmake.analysis.inference.identifier

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.IdeCodeBuilder
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Validates the plugin-local type inference model.
 *
 * These tests exercise repo-local dataflow and [XMakeType] mapping on top of xmake-backed
 * symbols. They are not direct proof of xmake specification behavior.
 */
class IdentifierTypeInferenceTest : XMakeTestCase() {

    fun testInfersTheTypeOfARecoveredHookParameter() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (ta<caret>rget
                    target:name()
                end)
            """.trimIndent(),
        )
        val context = LookupContext.forIdentifier(identifier)

        assertEquals(
            XMakeType.Instance(InstanceType("target")),
            IdentifierTypeInference.inferType(identifier, context),
        )
    }

    fun testInfersAnAliasOfARecoveredHookParameter() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target
                    local alias = target
                    local copy = <caret>alias
                end)
            """.trimIndent(),
        )
        val context = LookupContext.forIdentifier(identifier)

        assertEquals(
            XMakeType.Instance(InstanceType("target")),
            IdentifierTypeInference.inferType(identifier, context),
        )
    }

    fun testInfersCompleteHookParameterAndAliasTypes() {
        listOf(
            "target" to """
            target("demo")
                on_load(function (ta<caret>rget)
                    target:name()
                end)
            target_end()
            """,
            "option" to """
            option("feature")
                before_check(function (option)
                    local alias = option
                    local copy = <caret>alias
                end)
            option_end()
            """,
        ).forEach { (type, code) ->
            val identifier = identifierAtCaret(code.trimIndent())
            val context = LookupContext.forIdentifier(identifier)

            assertEquals(XMakeType.Instance(InstanceType(type)), IdentifierTypeInference.inferType(identifier, context))
        }
    }

    fun testInfersAHookParameterInsideAnIncompleteBody() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (ta<caret>rget)
                    local alias = target
                    alias:
                end)
            target_end()
            """.trimIndent(),
        )
        val context = LookupContext.forIdentifier(identifier)

        assertEquals(
            XMakeType.Instance(InstanceType("target")),
            IdentifierTypeInference.inferType(identifier, context),
        )
    }

    fun testInfersAModuleAliasInsideACompleteHook() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local alias = path
                    local copy = <caret>alias
                end)
            target_end()
            """.trimIndent(),
        )
        val context = LookupContext.forIdentifier(identifier)

        assertEquals(
            XMakeType.Module(ModulePath("path")),
            IdentifierTypeInference.inferType(identifier, context),
        )
    }

    fun testInfersAliasedModuleType() {
        inferType {
            targetHook(
                "test",
                body = """
                local p = path
                p.join("src", "main.c")
                local copy = <caret>p
                """,
            )
        }.isModule("path")
    }

    fun testDoesNotInferABareBuiltinFunctionBinding() {
        inferType {
            targetHook(
                body = """
                local copy = <caret>import
                """,
            )
        }.isUnknown()
    }

    fun testDoesNotInferTheTypeOfACallToAnUnknownFunction() {
        inferType {
            targetHook(
                body = """
                local p = nosuchfunction()
                local copy = <caret>p
                """,
            )
        }.isUnknown()
    }

    fun testDoesNotInferShadowedBuiltinModuleType() {
        inferType {
            """
            local path = {}
            local copy = <caret>path
            """.trimIndent()
        }.isUnknown()
    }

    fun testInfersImportReturnAliasModuleType() {
        inferType {
            targetHook(
                "test",
                body = """
                local json = import("core.base.json")
                local copy = <caret>json
                """,
            )
        }.isModule("core.base.json", hasUnknownMembers = true)
    }

    fun testDoesNotInferShadowedImportReturnAliasModuleType() {
        inferType {
            targetHook(
                "test",
                body = """
                local function import()
                end
                local json = import("core.base.json")
                local copy = <caret>json
                """,
            )
        }.isUnknown()
    }

    fun testInfersAnonymousImportReturnAliasModuleType() {
        inferType {
            targetHook(
                "test",
                body = """
                local json = import("core.base.json", {anonymous = true})
                local copy = <caret>json
                """,
            )
        }.isModule("core.base.json", hasUnknownMembers = true)
    }

    fun testDirectImportOfADynamicLocalModuleKeepsItsPathAndUnknownMembers() {
        myFixture.addFileToProject(
            "modules/dynamic.lua",
            """
            greet = make_greet()
            """.trimIndent()
        )

        inferType {
            targetHook(
                "test",
                body = """
                local dynamic = import("modules.dynamic")
                local copy = <caret>dynamic
                """,
            )
        }.isModule("modules.dynamic", hasUnknownMembers = true)
    }

    fun testInfersAliasedVerifiedHookParameterType() {
        inferType {
            targetHook(
                "test",
                body = """
                local t = target
                t:name()
                local copy = <caret>t
                """,
            )
        }.isInstance("target")
    }

    fun testInfersChainedAliasType() {
        inferType {
            targetHook(
                "test",
                body = """
                local p = path
                local q = p
                local copy = <caret>q
                """,
            )
        }.isModule("path")
    }

    fun testInfersLocalAliasTypeWhenShadowingAddImportsModule() {
        inferType {
            targetBlock(
                "test",
                body = """
                add_imports("core.base.json")
                on_load(function (target)
                    local json = path
                    local copy = <caret>json
                end)
                """,
            )
        }.isModule("path")
    }

    fun testDoesNotInferFunctionReturnedModuleType() {
        inferType {
            targetHook(
                "test",
                body = """
                local function get_path()
                    return path
                end
                local p = get_path()
                local copy = <caret>p
                """,
            )
        }.isUnknown()
    }

    fun testDoesNotInferFunctionReturnWhenBranchesReturnDifferentTypes() {
        inferType {
            targetHook(
                "test",
                body = """
                local json = import("core.base.json")
                local function pick(flag)
                    if flag then
                        return path
                    end
                    return json
                end
                local p = pick(true)
                local copy = <caret>p
                """,
            )
        }.isUnknown()
    }

    fun testDoesNotInferFunctionReturnAfterNilEarlyReturn() {
        inferType {
            targetHook(
                "test",
                body = """
                local function get_path(flag)
                    if flag then
                        return nil
                    end
                    return path
                end
                local p = get_path(true)
                local copy = <caret>p
                """,
            )
        }.isUnknown()
    }

    fun testDoesNotInferOuterFunctionReturnFromNestedFunction() {
        inferType {
            targetHook(
                "test",
                body = """
                local function get_path()
                    local function nested()
                        return path
                    end
                end
                local p = get_path()
                local copy = <caret>p
                """,
            )
        }.isUnknown()
    }

    fun testDoesNotInferFunctionReturnedVerifiedHookParameterType() {
        inferType {
            targetHook(
                "test",
                body = """
                local function get_target()
                    return target
                end
                local t = get_target()
                local copy = <caret>t
                """,
            )
        }.isUnknown()
    }

    fun testDoesNotInferComplexInitializerExpressionType() {
        inferType {
            targetHook(
                "test",
                body = """
                local json = import("core.base.json")
                local p = path or json
                local copy = <caret>p
                """,
            )
        }.isUnknown()
    }

    fun testDoesNotInferIncompleteInitializerType() {
        inferType {
            targetHook(
                "test",
                body = """
                local p =
                local copy = <caret>p
                """,
            )
        }.isUnknown()
    }

    fun testInfersPrimaryHookParameterTypes() {
        inferType {
            optionHook(body = """local copy = <caret>opt""")
        }.isInstance("option")

        inferType {
            packageHook("zlib", body = """local copy = <caret>pkg""")
        }.isInstance("package")

        inferType {
            toolchainHook(body = """local copy = <caret>tc""")
        }.isInstance("toolchain")

        inferType {
            targetHook(
                hook = "on_build_file",
                parameters = "t, sourcefile, opt",
                body = """local copy = <caret>t""",
            )
        }.isInstance("target")

        inferType {
            packageHook("zlib", hook = "on_source", body = """local copy = <caret>pkg""")
        }.isInstance("package")
    }

    fun testDoesNotInferNonPrimaryHookParameterTypes() {
        inferType {
            targetHook(
                hook = "on_build_file",
                parameters = "t, sourcefile, opt",
                body = """local copy = <caret>sourcefile""",
            )
        }.isUnknown()

        inferType {
            targetHook(
                hook = "on_build_file",
                parameters = "t, sourcefile, opt",
                body = """local copy = <caret>opt""",
            )
        }.isUnknown()

        inferType {
            ruleHook(
                hook = "on_buildcmd_file",
                parameters = "target, batchcmds, sourcefile, opt",
                body = """local copy = <caret>batchcmds""",
            )
        }.isUnknown()

        inferType {
            packageHook("zlib", hook = "on_download", parameters = "pkg, opt", body = """local copy = <caret>opt""")
        }.isUnknown()
    }

    fun testDoesNotInferMemberReturnTypesWithoutVerifiedReturnModel() {
        inferType {
            targetHook(
                body = """
                local dep = target:dep("core")
                local copy = <caret>dep
                """,
            )
        }.isUnknown()

        inferType {
            targetHook(
                body = """
                local pkg = target:pkg("zlib")
                local copy = <caret>pkg
                """,
            )
        }.isUnknown()

        inferType {
            optionHook(
                body = """
                local dep = opt:dep("small")
                local copy = <caret>dep
                """,
            )
        }.isUnknown()

        inferType {
            packageHook(
                body = """
                local dep = pkg:dep("zlib")
                local copy = <caret>dep
                """,
            )
        }.isUnknown()

        inferType {
            targetHook(
                body = """
                local r = target:rule("mode.debug")
                local copy = <caret>r
                """,
            )
        }.isUnknown()

        inferType {
            targetHook(
                body = """
                local cloned = target:rule("mode.debug"):clone()
                local copy = <caret>cloned
                """,
            )
        }.isUnknown()

        inferType {
            targetHook(
                body = """
                local name = target:name()
                local copy = <caret>name
                """,
            )
        }.isUnknown()
    }

    fun testInfersImportedModuleBindingTypes() {
        fun assertImportedModuleBinding(importStatement: String, bindingName: String) {
            inferType {
                targetHook(
                    body = """
                    $importStatement
                    local copy = <caret>$bindingName
                    """,
                )
            }.isModule("core.base.json", hasUnknownMembers = true)
        }

        assertImportedModuleBinding(
            importStatement = """import("core.base.json")""",
            bindingName = "json",
        )
        assertImportedModuleBinding(
            importStatement = """import("core.base.json", {alias = "j"})""",
            bindingName = "j",
        )
    }

    fun testInfersAnInheritedModuleUnderSuperOnly() {
        inferType {
            targetHook(
                body = """
                import("core.base.json", {inherit = true})
                local copy = <caret>_super
                """,
            )
        }.isModule("core.base.json", hasUnknownMembers = true)

        inferType {
            targetHook(
                body = """
                import("core.base.json", {inherit = true})
                local copy = <caret>json
                """,
            )
        }.isUnknown()
    }

    fun testUncalledFunctionDoesNotPublishItsGlobalAssignment() {
        inferType {
            """
            local function assign()
                leaked = path
            end
            local copy = <caret>leaked
            """.trimIndent()
        }.isUnknown()
    }

    fun testSkippedBranchDoesNotPublishItsGlobalAssignment() {
        inferType {
            """
            if false then
                leaked = path
            end
            local copy = <caret>leaked
            """.trimIndent()
        }.isUnknown()
    }

    fun testExecutedBranchPublishesItsGlobalAssignment() {
        inferType {
            """
            if true then
                leaked = path
            end
            local copy = <caret>leaked
            """.trimIndent()
        }.isModule("path")
    }

    fun testInfersTopLevelImplicitGlobalAssignmentType() {
        inferType {
            """
            leaked = path
            local copy = <caret>leaked
            """.trimIndent()
        }.isModule("path")
    }

    private fun inferType(code: IdeCodeBuilder.() -> String): InferredTypeResult {
        val builder = IdeCodeBuilder()
        val declaration = identifierAtCaret(builder.code())
        return InferredTypeResult(
            IdentifierTypeInference.inferType(declaration, LookupContext.forIdentifier(declaration))
        )
    }

    private class InferredTypeResult(private val inferred: XMakeType?) {
        fun isModule(
            expectedModule: String,
            hasUnknownMembers: Boolean = false
        ): InferredTypeResult {
            assertEquals(
                "Expected inferred module type for '$expectedModule'",
                XMakeType.Module(ModulePath(expectedModule), hasUnknownMembers),
                inferred
            )
            return this
        }

        fun isInstance(expectedTypeName: String): InferredTypeResult {
            assertEquals(
                "Expected inferred instance type '$expectedTypeName'",
                XMakeType.Instance(InstanceType(expectedTypeName)),
                inferred
            )
            return this
        }

        fun isUnknown() {
            assertNull("Expected no inferred type", inferred)
        }

    }

}
