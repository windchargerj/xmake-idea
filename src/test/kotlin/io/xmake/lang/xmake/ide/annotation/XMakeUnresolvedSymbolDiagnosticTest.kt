package io.xmake.lang.xmake.ide.annotation

import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.toTestCatalog
import io.xmake.project.language.XMakeApis

/**
 * Baseline unresolved-symbol diagnostics for stable lexical/domain behavior.
 *
 * This suite keeps Lua/xmake-visible baseline checks such as lexical scoping,
 * assignment behavior, table-field access, and directly available builtin
 * modules. Analysis-assisted cases live in
 * [XMakeUnresolvedSymbolDiagnosticAnalysisTest].
 */
class XMakeUnresolvedSymbolDiagnosticTest : XMakeTestCase() {

    fun testUndefinedVariable() {
        code {
            """
            local x = 1
            local copy = x
            local bad = y
            """.trimIndent()
        }.highlighting {
            errorAt("y").contains("Unresolved variable 'y'")
        }
    }

    fun testFunctionParameterResolves() {
        code {
            """
            local function greet(name)
                local copy = name
            end
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }

    fun testNestedBlockDoesNotLeakLocal() {
        code {
            """
            if true then
                local scoped = 1
            end
            local bad = scoped
            """.trimIndent()
        }.highlighting {
            errorAt("scoped").contains("Unresolved variable 'scoped'")
        }
    }

    fun testAssignmentTargetIsNotUnresolved() {
        code {
            """
            value = 1
            local copy = value
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }

    /** No runtime catalog, no "unresolved": the API and builtin module names of xmake are then
     *  as unknown as a typo, and so is any global an included file declares. */
    fun testNothingIsUnresolvedWithoutTheRuntimeCatalog() {
        val scenario = codeWithApiAndBuiltinCalls()

        useCatalog(FakeXMakeCatalogSource())

        scenario.highlighting {
            clean()
        }
    }

    /** A catalog xmake answered with nothing knows as little as no catalog. */
    fun testNothingIsUnresolvedWithAnEmptyRuntimeCatalog() {
        val scenario = codeWithApiAndBuiltinCalls()
        val emptyCatalog = FakeXMakeCatalogSource().apply {
            publishApi(XMakeApis().toTestCatalog())
        }
        useCatalog(emptyCatalog)

        scenario.highlighting {
            clean()
        }
    }

    /** The verdict returns with the catalog, the file itself unchanged. */
    fun testUnresolvedReturnsWithTheRuntimeCatalog() {
        val source = FakeXMakeCatalogSource()
        val scenario = codeWithApiAndBuiltinCalls()
        useCatalog(source)

        scenario.highlighting {
            clean()
        }

        publishRuntimeApiTypes()

        scenario.highlighting {
            errorAt("zz_unknown_call").contains("Unresolved function 'zz_unknown_call'")
            errorAt("y").contains("Unresolved variable 'y'")
            noWarnings()
        }
    }

    private fun codeWithApiAndBuiltinCalls() =
        code {
            """
            set_version("3.0.0")
            target("demo")
                set_kind("binary")
                on_load(function (t)
                    import("core.base.option")
                    local env = os.getenv("HOME")
                end)
            target_end()
            zz_unknown_call()
            local bad = y
            """.trimIndent()
        }

    private fun useCatalog(source: FakeXMakeCatalogSource) {
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, source, testRootDisposable)
    }

    fun testMissingBaseInFieldAssignmentIsUnresolved() {
        code {
            """
            missing.field = 1
            """.trimIndent()
        }.highlighting {
            errorAt("missing").contains("Unresolved variable 'missing'")
        }
    }

    fun testTableFieldAccessIsNotUnresolved() {
        code {
            """
            local obj = {}
            local value = obj.field
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }

    fun testModuleFunctionIsNotUnresolved() {
        code {
            """
            local joined = path.join("src", "main.c")
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }

    fun testEditorRecoveryDescriptionApiCallHeadIsNotUnresolved() {
        code {
            """
            target("demo")
                set_ki<caret>nd
            target_end()
            """.trimIndent()
        }.highlighting {
            noMessageAtCaretStartingWith("Unresolved ")
        }
    }

    fun testValidationDiagnosticIsNotReportedAsUnresolvedInspection() {
        code {
            """
            target("demo")
                on_load(function (target)
                    set_<caret>project("demo")
                end)
            target_end()
            """.trimIndent()
        }.highlighting {
            noMessageAtCaretStartingWith("Unresolved ")
        }
    }

    fun testDifferentModuleFunctionMemberIsNotUnresolved() {
        code {
            """
            local joined = path.join("src", "main.c")
            local normalized = path.normalize("src/../main.c")
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }

    fun testGenericForLoopVariablesResolveOnlyInsideLoop() {
        code {
            """
            for _, name in ipairs({"pthread", "dl"}) do
                local copy = name
            end
            local bad = name
            """.trimIndent()
        }.highlighting {
            errorAt("name").contains("Unresolved variable 'name'")
        }
    }

    fun testNumericForLoopVariableResolvesOnlyInsideLoop() {
        code {
            """
            for i = 1, 3 do
                local copy = i
            end
            local bad = i
            """.trimIndent()
        }.highlighting {
            errorAt("i").contains("Unresolved variable 'i'")
        }
    }

    fun testGotoLabelReferenceIsNotUnresolved() {
        code {
            """
            goto done
            ::done::
            """.trimIndent()
        }.highlighting {
            clean()
        }
    }
}
