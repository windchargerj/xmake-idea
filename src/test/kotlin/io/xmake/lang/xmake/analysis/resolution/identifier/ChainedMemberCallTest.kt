package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL

/** A suffix is applied to the preceding value, not to the original module. */
class ChainedMemberCallTest : XMakeTestCase() {
    fun testNavigationKeepsFirstCallAndLexicalRootsWithoutBorrowingExports() = code {
        file("mods/probe.lua", luaModule("run", "second") + "\nfunction first() return {} end")
        targetHook(body = """
            local m = import("mods.probe")
            local index = "child"
            m.run()
            m.second()
            m().run()
            m[index].run()
            m.first().second()
        """)
    }.editor {
        val module = projectFile("mods/probe.lua")
        fun checkExport(name: String, uses: Int) {
            val targets = identifiers(name).map { file.findReferenceAt(it.textOffset)?.resolve()?.navigationElement }
            assertEquals(name, uses, targets.size)
            val direct = requireNotNull(targets.first()) { "m.$name" }
            assertEquals(name, module.virtualFile, direct.containingFile.virtualFile)
            // A plain-text module may expose the entire file as one leaf.
            val declaration = requireNotNull(module.findElementAt(module.text.indexOf("$name()")))
            assertEquals(name, declaration.textOffset, direct.textOffset)
            for (target in targets.drop(1)) assertNull("Unexpected export m.$name", target)
        }
        checkExport("run", 3)
        checkExport("second", 2)
        checkExport("first", 1)

        val roots = identifiers("m")
        assertEquals(6, roots.size)
        for (root in roots.drop(1)) {
            assertEquals(roots.first(), file.findReferenceAt(root.textOffset)?.resolve()?.navigationElement)
        }
    }

    fun testFirstCallKeepsItsHighlight() = code {
        targetHook(body = """path.jo<caret>in("a", "b").unknown()""")
    }.highlighting {
        caretHas(XMAKE_LUA_FUNCTION_CALL)
        noErrors()
    }

    fun testOnlyTheKnownReceiverCanHaveAMissingMember() = code {
        targetHook(body = """
            local index = "child"
            path.missing_first().join()
            path[index].missing_after_index()
            path.join("a", "b").missing_after_call()
            target:name():missing_after_method()
        """)
    }.highlighting {
        onlyErrorsAt("missing_first")
        semanticErrorAt("missing_first").contains("Unresolved function")
    }

    fun testMissingReceiverIsReportedAtTheRoot() = code {
        targetHook(body = """missing_root["child"].run()""")
    }.highlighting {
        onlyErrorsAt("missing_root")
        semanticErrorAt("missing_root").contains("Unresolved variable")
    }

    fun testCatalogPathCannotContinueAcrossACallOrAnIndex() {
        publishInstallationWithCoreModules()
        code {
            targetHook(body = """
                import("core")
                core.base.json.encode({})
                core.base().json.encode({})
                core["child"].base.json.encode({})
            """)
        }.editor {
            val names = identifiers("encode")
            assertEquals(3, names.size)
            val targets = names.map { file.findReferenceAt(it.textOffset)?.resolve() }
            assertNotNull(targets.first())
            assertNull(targets[1])
            assertNull(targets[2])
        }
    }

    fun testAMemberOnAnUnknownResultCannotBorrowALocalOrGlobalCall() = code {
        targetHook(body = """
            local function run() end
            local t = {}
            t[1].ru<caret>n()
            t[1].set_project("name")
        """)
    }.highlighting {
        caretDoesNotHave(XMAKE_LUA_FUNCTION_CALL)
        noErrors()
    }

    fun testMalformedMethodDoesNotTurnTheSuffixIntoALocalCall() {
        val scenario = code {
            targetHook(body = """
                local function run() end
                m:field.ru<caret>n()
            """)
        }
        scenario.editor { assertNull(file.findReferenceAt(caretOffset)?.resolve()) }
        scenario.highlighting { caretDoesNotHave(XMAKE_LUA_FUNCTION_CALL) }
    }
}
