package io.xmake.lang.xmake.ide.annotation.highlighting

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes

/**
 * Baseline semantic highlighting tests for stable user-visible categories.
 *
 * This suite covers direct description/script/configuration-domain highlighting plus stable
 * lexical categories such as locals, parameters, labels, and imported module
 * calls that do not rely on deeper semantic-model lifting.
 *
 * Incomplete-input behavior is intentionally conservative in the current
 * precise-only architecture and does not live in a separate recovery suite.
 * Analysis-assisted alias/return-type/verified receiver cases live in
 * [XMakeSemanticHighlightingAnalysisTest].
 */
class XMakeSemanticHighlightingTest : XMakeTestCase() {

    fun testConfigurationStructureHighlightingUsesConfigurationDomainPalette() {
        fun assertConfigurationDomainApi(source: String) {
            code { source.trimIndent() }.highlighting {
                caretHas(XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API)
            }
        }

        assertConfigurationDomainApi(
            """
            tar<caret>get("demo")
                set_kind("binary")
            target_end()
            """
        )
        assertConfigurationDomainApi(
            """
            target("demo")
                set_kind("binary")
            target_<caret>end()
            """
        )
        assertConfigurationDomainApi(
            """
            name<caret>space("demo")
                target("hello")
                    set_kind("binary")
                target_end()
            namespace_end()
            """
        )
        assertConfigurationDomainApi(
            """
            namespace("demo")
                target("hello")
                    set_kind("binary")
                target_end()
            namespace_<caret>end()
            """
        )
    }

    fun testHookParameterDoesNotReuseConfigurationDomainHighlighting() {
        code {
            """
                target("demo")
                    after_build(function (ta<caret>rget)
                    end)
                target_end()
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_PARAMETER)
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API)
        }
    }

    fun testDescriptionApiHighlightingOnPlainCall() {
        code {
            """
                target("demo")
                    after_bu<caret>ild(function (target)
                    end)
                target_end()
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL)
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL)
        }
    }

    fun testScriptApiHighlightingOnPlainCall() {
        code {
            """
                target("demo")
                    after_build(function (target)
                        im<caret>port("core.base.json", {alias = "j"})
                    end)
                target_end()
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL)
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL)
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL)
        }
    }

    fun testDescriptionBuiltinFunctionHighlightingOnPlainCall() {
        code {
            """
                target("demo")
                    for _, source in ip<caret>airs({"src/main.c"}) do
                        add_files(source)
                    end
                target_end()
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL)
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL)
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL)
        }
    }

    fun testLocalVariableUsageHighlighting() {
        fun assertLocalVariable(source: String) {
            code { source.trimIndent() }.highlighting {
                caretHas(XMakeTextAttributes.XMAKE_LUA_LOCAL_VARIABLE)
            }
        }

        assertLocalVariable(
            """
            local value = 1
            local copy = va<caret>lue
            """
        )
        assertLocalVariable(
            """
            for _, name in ipairs({"pthread", "dl"}) do
                local copy = na<caret>me
            end
            """
        )
    }

    fun testParameterUsageHighlighting() {
        code {
            """
                local function greet(name)
                    local copy = na<caret>me
                end
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_PARAMETER)
        }
    }

    fun testHookMethodReceiverUsesParameterHighlighting() {
        code { targetHook(body = "tar<caret>get:name()") }.highlighting {
            clean()
            caretHas(XMakeTextAttributes.XMAKE_LUA_PARAMETER)
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API)
        }
    }

    fun testLocallyImportedReceiverUsesLocalVariableHighlighting() {
        code {
            targetHook(body = """
                local j = import("core.base.json")
                <caret>j.encode({})
            """)
        }.highlighting {
            clean()
            caretHas(XMakeTextAttributes.XMAKE_LUA_LOCAL_VARIABLE)
        }
    }

    fun testQualifierDoesNotReadASameNamedLocalWhenTheRootIsMissing() {
        code {
            targetHook(body = """
                local codec = {}
                missing.co<caret>dec.encode({})
            """)
        }.highlighting {
            onlyErrorsAt("missing")
            semanticErrorAt("missing").contains("Unresolved variable 'missing'")
            caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_LOCAL_VARIABLE)
        }
    }

    fun testFunctionDeclarationHighlighting() {
        fun assertFunctionDeclaration(source: String, rejectsTableField: Boolean = false) {
            code { source.trimIndent() }.highlighting {
                caretHas(XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION)
                if (rejectsTableField) {
                    caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD)
                }
            }
        }

        assertFunctionDeclaration(
            """
            local function gre<caret>et(name)
                return name
            end
            """
        )
        assertFunctionDeclaration(
            """
            local mod = {}
            function mod.fo<caret>o()
            end
            """,
            rejectsTableField = true,
        )
    }

    fun testLocalFunctionCallHighlighting() {
        code {
            """
                local function greet(name)
                    return name
                end
                gre<caret>et("codex")
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL)
            caretDoesNotHave(
                XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL,
                XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL
            )
        }
    }

    fun testModuleMemberGainsCallHighlightOnlyAfterTypingParentheses() = code {
        targetHook(body = """
            import("core.base.json", {alias = "j"})
            j.enco<caret>de
        """)
    }.editor {
        val member = identifierAtCaret().textRange
        highlighting {
            caretDoesNotHave(
                XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD,
                XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL,
            )
            noMessageAtCaretStartingWith("Unresolved ")
        }

        editor.caretModel.moveToOffset(member.endOffset)
        myFixture.type("()")
        editor.caretModel.moveToOffset(member.startOffset)
        highlighting { caretHas(XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL) }
    }

    fun testModuleFunctionHighlightingOnMember() {
        code {
            """
                local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL)
            caretDoesNotHave(
                XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL,
                XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL,
                XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD
            )
        }
    }

    fun testVerifiedHookReceiverHasInstanceMethodHighlightingOnMember() {
        code {
            """
                target("test")
                    on_load(function (target)
                        target:a<caret>dd("defines", "DEBUG")
                    end)
                target_end()
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
        }
    }

    fun testImportedModuleFunctionHighlightingOnMember() {
        fun assertImportedModuleFunction(source: String) {
            code { source.trimIndent() }.highlighting {
                caretHas(XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL)
                caretDoesNotHave(XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD)
            }
        }

        assertImportedModuleFunction(
            """
            target("demo")
                after_build(function (target)
                    import("core.base.json", {alias = "j"})
                    j.enco<caret>de({})
                end)
            target_end()
            """
        )
        assertImportedModuleFunction(
            """
            target("demo")
                add_imports("core.base.json")
                after_build(function (target)
                    json.enco<caret>de({})
                end)
            target_end()
            """
        )
    }

    fun testImportAliasTableKeyHighlighting() {
        code {
            """
                target("demo")
                    after_build(function (target)
                        import("core.base.json", {ali<caret>as = "j"})
                    end)
                target_end()
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_TABLE_KEY)
        }
    }

    fun testTableFieldHighlighting() {
        code {
            """
                local payload = {name = "demo"}
                local copy = payload.na<caret>me
            """.trimIndent()
        }.highlighting {
            caretHas(XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD)
        }
    }

    fun testLabelHighlighting() {
        fun assertLabel(source: String) {
            code { source.trimIndent() }.highlighting {
                caretHas(XMakeTextAttributes.XMAKE_LUA_LABEL)
            }
        }

        assertLabel(
            """
            ::do<caret>ne::
            goto done
            """
        )
        assertLabel(
            """
            goto do<caret>ne
            ::done::
            """
        )
    }
}
