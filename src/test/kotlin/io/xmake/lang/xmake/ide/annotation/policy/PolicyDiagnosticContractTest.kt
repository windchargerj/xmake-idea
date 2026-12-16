package io.xmake.lang.xmake.ide.annotation.policy

import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyDefinition
import io.xmake.lang.xmake.catalog.policy.XMakePolicyName
import io.xmake.lang.xmake.catalog.policy.XMakePolicyValueSchema
import io.xmake.lang.xmake.catalog.policy.XMakeRuntimePolicyFacts

class PolicyDiagnosticContractTest : XMakeTestCase() {

    fun testLexicallyShadowedSetPolicyDoesNotAnnotate() = code {
        """
            local set_policy = function(name, value) end
            set_policy("missing.policy", true)
        """
    }.highlighting {
        clean()
    }

    fun testOnlyTheBuiltinPolicyCallIsCheckedAcrossAGlobalReplacement() = code {
        """
            set_policy("missing.before", true)
            function set_policy(name, value) end
            set_policy("missing.after", true)
        """
    }.highlighting {
        onlyWarningsAt("\"missing.before\"")
        warningAt("\"missing.before\"").contains("Unknown Xmake policy")
        noErrors()
    }

    fun testPolicyCallWithBuiltinAndLuaInvocationsDoesNotAnnotate() = code {
        """
            function configure() set_policy("missing.mixed", true) end
            configure()
            function set_policy(name, value) end
            configure()
        """
    }.highlighting { clean() }

    fun testMemberAccessSetPolicyDoesNotAnnotate() = code {
        """
            local helper = {}
            function helper:set_policy(name, value) end
            helper:set_policy("missing.policy", true)
            helper.set_policy("missing.policy", true)
        """
    }.highlighting {
        clean()
    }

    fun testSetPolicyWithNoArgumentsDoesNotCrash() = code {
        """
            set_policy()
        """
    }.highlighting {
        clean()
    }

    fun testSetPolicyWithNonStringFirstArgumentDoesNotCrash() = code {
        """
            set_policy(42, true)
        """
    }.highlighting {
        clean()
    }

    fun testSetPolicyVariableReferenceFirstArgDoesNotAnnotate() = code {
        """
            local name = "missing.policy"
            set_policy(name, true)
        """
    }.highlighting {
        clean()
    }

    fun testKnownPolicyNamesProduceNoWarning() = code {
        """
            set_policy("check.auto_ignore_flags", true)
            set_policy("compatibility.version", "3.0")
            set_policy("build.c++.msvc.runtime", "MD")
        """
    }.highlighting {
        clean()
    }

    fun testUnavailablePolicyCatalogSuppressesUnknownWarning() {
        replacePolicySource(FakeXMakeCatalogSource())

        code {
            """set_policy("missing.policy", true)"""
        }.highlighting {
            clean()
        }
    }

    fun testReadyEmptyPolicyCatalogReportsUnknownWarning() {
        replacePolicySource(readyPolicySource())

        code {
            """set_policy("missing.policy", true)"""
        }.highlighting {
            onlyWarningsAt("\"missing.policy\"")
            warningAt("\"missing.policy\"").contains("Unknown Xmake policy")
            noErrors()
        }
    }

    fun testPolicyOnlyCatalogStillRespectsGlobalLuaBindings() {
        replacePolicySource(readyPolicySource())
        code {
            """
                set_policy("builtin.policy", true)
                function configure() set_policy("mixed.policy", true) end
                configure()
                function set_policy(name, value) end
                configure()
                set_policy("lua.policy", true)
            """
        }.highlighting {
            onlyWarningsAt("\"builtin.policy\"")
            warningAt("\"builtin.policy\"").contains("Unknown Xmake policy")
            noErrors()
        }
    }

    fun testReadyPolicyCatalogAnnotatesAKnownPolicyAsClean() {
        replacePolicySource(readyPolicySource("known.policy"))

        code {
            """set_policy("known.policy", true)"""
        }.highlighting {
            clean()
        }
    }

    fun testLongBracketKnownPolicyProducesNoWarning() {
        replacePolicySource(readyPolicySource("strict"))

        code {
            """set_policy([[strict]], true)"""
        }.highlighting {
            clean()
        }
    }

    fun testLongBracketUnknownPolicyNamesTheContent() {
        replacePolicySource(readyPolicySource())

        code {
            """set_policy([[missing]], true)"""
        }.highlighting {
            onlyWarningsAt("[[missing]]")
            warningAt("[[missing]]").contains("Unknown Xmake policy 'missing'")
            noErrors()
        }
    }

    private fun readyPolicySource(vararg names: String): FakeXMakeCatalogSource =
        FakeXMakeCatalogSource().apply {
            publishPolicy(
                XMakePolicyCatalog.from(
                    XMakeRuntimePolicyFacts(
                        names.map { name ->
                            XMakePolicyDefinition(
                                name = XMakePolicyName(name),
                                description = "",
                                valueSchema = XMakePolicyValueSchema.Unknown,
                            )
                        },
                    ),
                ),
            )
        }

    private fun replacePolicySource(source: FakeXMakeCatalogSource) {
        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            source,
            testRootDisposable,
        )
    }
}
