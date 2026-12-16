package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.XMakeTestCase

class XMakeDeclaredNameCompletionTest : XMakeTestCase() {

    fun testBareDependencyOffersBothLocalVariablesAndTargets() {
        code {
            """
            target("demo")
            local dep_list = {"demo"}
            target("app")
                add_deps(de<caret>)
            target_end()
            """
        }.completion {
            shows("dep_list", "demo")
        }
    }

    fun testSelectingATargetReplacesTheEntireDependencyName() {
        code {
            """
            target("app")
            target_end()
            target("demo")
                add_deps("ap<caret>px")
            target_end()
            """
        }.completionInsertion(select = "app") {
            documentContains("""add_deps("app")""")
            caretAfterFirst("""add_deps("app""")
        }
    }

    fun testCurrentTargetIsVisibleToAddDeps() {
        code { targetBlock("app", body = """add_deps("ap<caret>")""") }.completionInsertion {
            documentContains("""add_deps("app")""")
        }
    }

    fun testDependencyFromAnIncludedDirectory() {
        code {
            file("sub/xmake.lua", """target("libfoo") set_kind("static") target_end()""")
            """
            includes("sub")
            target("app")
                add_deps("lib<caret>")
            target_end()
            """
        }.completionInsertion {
            documentContains("""add_deps("libfoo")""")
        }
    }

    fun testDependencyFromAnIncludedLuaFile() {
        code {
            file("targets.lua", """target("fromlua") set_kind("binary") target_end()""")
            """
            includes("targets.lua")
            target("app")
                add_deps("from<caret>")
            target_end()
            """
        }.completionInsertion {
            documentContains("""add_deps("fromlua")""")
        }
    }

    fun testTargetDeclaredWithoutParentheses() {
        code {
            """
            target "sugar"
            target("app")
                add_deps("su<caret>")
            target_end()
            """
        }.completionInsertion {
            documentContains("""add_deps("sugar")""")
        }
    }

    fun testIncludedTargetDeclaredWithoutParentheses() {
        code {
            file("sub/xmake.lua", """target "lib"""")
            """
            includes("sub")
            target("app")
                add_deps("li<caret>")
            target_end()
            """
        }.completionInsertion {
            documentContains("""add_deps("lib")""")
        }
    }

    fun testShadowedTargetInAnIncludeDoesNotDeclareADependency() {
        code {
            file("shadow.lua", """local target = function () end target("applesauce")""")
            """
            includes("shadow.lua")
            target("apple")
            target_end()
            target("demo")
                add_deps("appl<caret>")
            target_end()
            """
        }.completionInsertion {
            documentContains("""add_deps("apple")""")
        }
    }

    fun testRulesCombineProjectDeclarationsWithBuiltinRules() {
        publishRuntimeApiTypes(builtinRules = listOf("c++.build", "mode.debug"))
        code {
            """
            rule("myrule")
                set_extensions(".c")
            rule_end()
            target("demo")
                add_rules("m<caret>")
            target_end()
            """
        }.completion {
            shows("mode.debug", "myrule")
            hides("c++.build")
        }
    }

    fun testAddOptionsListsProjectOptions() {
        code {
            """
            option("opt_a")
            option_end()
            option("opt_b")
            option_end()
            target("demo")
                add_options("opt<caret>")
            target_end()
            """
        }.completion {
            shows("opt_a", "opt_b")
        }
    }

    fun testOptionDependenciesNameOptionsEvenWhenATargetMatches() {
        code {
            """
            target("frontend")
            target_end()
            option("fast")
            option_end()
            option("demo")
                add_deps("f<caret>")
            option_end()
            """
        }.completionInsertion {
            documentContains("""add_deps("fast")""")
        }
    }

    fun testPositionalOptionDependenciesCompleteEvenBesideKeyedFields() = code {
        """
        target("fast_target")
        option("fast_debug")
        option("fast_release")
        option("feature")
            add_deps("other", {"fast_<caret>", note = "fast_debug"})
        """
    }.completion {
        shows("fast_debug", "fast_release")
        hides("fast_target")
    }

    fun testAStringKeyedOptionDoesNotOfferDependencyNames() = code {
        """
        target("fast_debug")
        target("fast_release")
        target("app")
            add_deps("other", {["note"] = "fast_<caret>"})
        """
    }.completion {
        hides("fast_debug", "fast_release")
    }

    fun testRequireConfsCompletesPackagesAfterTheFirstArgument() = code {
        """
        package("local_png")
        package_end()
        package("local_zip")
        package_end()
        add_requireconfs("first", {"local_<caret>"}, {configs = {shared = true}})
        """
    }.completion {
        shows("local_png", "local_zip")
    }

    fun testHelperUsesTheCallingOptionsDependencies() {
        code {
            """
            target("frontend")
            target_end()
            option("fast")
            option_end()
            function common()
                add_deps("f<caret>")
            end
            option("demo")
                common()
            option_end()
            """
        }.completionInsertion {
            documentContains("""add_deps("fast")""")
        }
    }
}
