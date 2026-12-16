package io.xmake.lang.xmake.analysis.description.project

import io.xmake.lang.XMakeTestCase

class DescriptionExecutionOrderTest : XMakeTestCase() {

    fun testReinstallingDoesNotResetTheLocalCapturedByASavedClosure() = code {
        """
        local function install()
            local function declare() target("default") end
            function save_target()
                function register_saved() declare() end
                function declare() target("custom") end
            end
        end
        install()
        save_target()
        install()
        register_saved()
        target("app")
            add_deps("cu<caret>stom")
        """
    }.editor {
        assertEquals(listOf("app", "custom"), XMakeDeclarations.shortNames(file, "target"))
        val dependency = requireNotNull(file.findReferenceAt(caretOffset))
        val declaration = requireNotNull(dependency.resolve())
        assertEquals(file.text.indexOf("\"custom\""), declaration.textRange.startOffset)
    }

    fun testChainedCallRunsPrepareBeforeEvaluatingTheNextArgument() = code {
        """
        target("app")
        status = "before"
        local function prepare()
            status = "ready"
            return function(value) print(value) end
        end
        local function argument()
            return sta<caret>tus
        end
        prepare()(argument())
        """
    }.editor {
        val (_, ready) = identifiers("status")
        val reference = requireNotNull(file.findReferenceAt(caretOffset))
        assertSame(ready, reference.resolve()?.navigationElement)
    }

    fun testDependencyCompletionFollowsLuaShortCircuitEvaluation() = code {
        """
        local a = false and target("disabled")
        local b = true or target("unused")
        local c = 0 and target("zero")
        local d = nil or target("fallback")
        target("app")
            add_deps("<caret>")
        """
    }.completion {
        shows("zero", "fallback")
        hides("disabled", "unused")
    }

    fun testReturnEvaluatesItsCallAndSkipsOnlyTheRestOfTheFunction() = code {
        """
        local function register()
            target("selected")
        end
        local function configure()
            if true then return register() end
            target("unreachable")
        end
        configure()
        target("app")
        """
    }.editor {
        assertEquals(listOf("app", "selected"), XMakeDeclarations.shortNames(file, "target"))
    }

    fun testRecursiveCallAfterReloadingItsDefinitionReturnsToTheCaller() = code {
        file("defs/xmake.lua", """
            origin = "defs"
            function reload_once(again)
                if not again then return end
                includes("defs")
                reload_once(false)
            end
        """)
        """
        includes("defs")
        origin = "caller"
        reload_once(true)
        print(or<caret>igin)
        target("after_reload")
        """
    }.editor {
        val reference = requireNotNull(file.findReferenceAt(caretOffset))
        val write = requireNotNull(reference.resolve()).navigationElement
        assertSame(projectFile("defs/xmake.lua"), write.containingFile)
        assertEquals(listOf("after_reload"), XMakeDeclarations.shortNames(file, "target"))
    }
}
