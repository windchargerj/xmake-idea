package io.xmake.lang.xmake.analysis.description.hooks

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType

class PsiDescriptionAddImportsOwnerScopeTest : XMakeTestCase() {

    fun testRootDescriptionUsesOnlyTargetApiGate() {
        val call = addImportsCall("add_imports(\"core.base.json\")")
        val queriedApis = mutableListOf<String>()

        assertEquals(
            ConfigurationDomainType.TARGET,
            PsiDescriptionAddImportsOwnerScope.resolve(call) { apiName ->
                queriedApis += apiName
                true
            },
        )
        assertEquals(listOf("target.add_imports"), queriedApis)

        assertNull(PsiDescriptionAddImportsOwnerScope.resolve(call) { false })
    }

    fun testSupportedConfigurationOwnersUseExactApiGate() {
        val cases = listOf(
            Triple("target", ConfigurationDomainType.TARGET, "target.add_imports"),
            Triple("option", ConfigurationDomainType.OPTION, "option.add_imports"),
            Triple("rule", ConfigurationDomainType.RULE, "rule.add_imports"),
            Triple("package", ConfigurationDomainType.PACKAGE, "package.add_imports"),
        )

        cases.forEach { (owner, expectedType, expectedApi) ->
            val call = addImportsCall(
                """
                $owner("demo")
                    add_imports("core.base.json")
                ${owner}_end()
                """.trimIndent(),
            )
            val queriedApis = mutableListOf<String>()

            assertEquals(
                expectedType,
                PsiDescriptionAddImportsOwnerScope.resolve(call) { apiName ->
                    queriedApis += apiName
                    apiName == expectedApi
                },
            )
            assertEquals(listOf(expectedApi), queriedApis)
            assertNull(PsiDescriptionAddImportsOwnerScope.resolve(call) { false })
        }
    }

    fun testTaskAndToolchainReturnNullWithoutApiLookup() {
        listOf("task", "toolchain").forEach { owner ->
            val call = addImportsCall(
                """
                $owner("demo")
                    add_imports("core.base.json")
                ${owner}_end()
                """.trimIndent(),
            )

            assertNull(
                PsiDescriptionAddImportsOwnerScope.resolve(call) { apiName ->
                    fail("unhandled owner must not query API availability: $apiName")
                    true
                },
            )
        }
    }

    fun testScriptContextDoesNotUseDescriptionRootFallback() {
        val call = addImportsCall(
            """
            target("demo")
                on_load(function (target)
                    add_imports("core.base.json")
                end)
            target_end()
            """.trimIndent(),
        )

        assertNull(
            PsiDescriptionAddImportsOwnerScope.resolve(call) { apiName ->
                fail("script context must not query description owner availability: $apiName")
                true
            },
        )
    }

    private fun addImportsCall(code: String): LuaFunctionCall {
        val file = configureXMakeLua(code)
        return requireNotNull(
            PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
                .singleOrNull { it.calleeName == "add_imports" },
        )
    }
}
