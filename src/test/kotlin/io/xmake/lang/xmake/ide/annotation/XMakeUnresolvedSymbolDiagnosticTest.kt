package io.xmake.lang.xmake.ide.annotation

import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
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
            onlyErrorsAt("y")
            semanticErrorAt("y").contains("Unresolved variable 'y'")
            noWarnings()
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
            local bad = <caret>scoped
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("scoped")
            semanticErrorAt("scoped").contains("Unresolved variable 'scoped'")
            caretHasError()
            noWarnings()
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
        clearApiCatalog()
        codeWithApiAndBuiltinCalls().highlighting {
            clean()
        }

        val api = project.xmakeAnalysis.catalog
        val identifiers = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
        val call = identifiers.single { it.name == "zz_unknown_call" }
        val variable = identifiers.single { it.name == "y" }
        fun diagnosticsOf(element: LuaIdentifier) = requireNotNull(IdentifierSemanticQuery.view(element)).diagnostics

        assertFalse(api.isRuntimeCatalogReady)
        assertTrue(diagnosticsOf(call).isEmpty())
        assertTrue(diagnosticsOf(variable).isEmpty())

        myFixture.highlightAfterCatalogChange({ publishRuntimeApiTypes() }) {
            assertTrue(api.isRuntimeCatalogReady)
            assertEquals(XMakeDiagnosticKind.UNRESOLVED_FUNCTION, diagnosticsOf(call).single().kind)
            assertEquals(XMakeDiagnosticKind.UNRESOLVED_VARIABLE, diagnosticsOf(variable).single().kind)
        }.apply {
            onlyErrorsAt("zz_unknown_call", "y")
            semanticErrorAt("zz_unknown_call").contains("Unresolved function 'zz_unknown_call'")
            semanticErrorAt("y").contains("Unresolved variable 'y'")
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
            onlyErrorsAt("missing")
            semanticErrorAt("missing").contains("Unresolved variable 'missing'")
            noWarnings()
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
            onlyErrorsAt("set_project")
            semanticErrorAt("set_project").contains("not available in script domain")
            noWarnings()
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
            local bad = <caret>name
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("name")
            semanticErrorAt("name").contains("Unresolved variable 'name'")
            caretHasError()
            noWarnings()
        }
    }

    fun testNumericForLoopVariableResolvesOnlyInsideLoop() {
        code {
            """
            for i = 1, 3 do
                local copy = i
            end
            local bad = <caret>i
            """.trimIndent()
        }.highlighting {
            onlyErrorsAt("i")
            semanticErrorAt("i").contains("Unresolved variable 'i'")
            caretHasError()
            noWarnings()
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
