package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase

class ImportNameIndexesTest : XMakeTestCase() {

    fun testFirstInheritedFunctionWinsAndLaterModulesCanAddNewNames() {
        code {
            file("one.lua", luaModule("shared"))
            file("two.lua", luaModule("shared", "other"))
            file("three.lua", luaModule("shared"))
            targetHook(
                body = """
                    inherit("one")
                    inherit("two")
                    inherit("one")
                    inherit("three")
                """
            )
        }.editor {
            imports().inheritedApi("shared").isExposedAs("one.shared")
                .inheritedApi("other").isExposedAs("two.other")
                .visibleName("_super").fromImport("three")
            val view = project.testImportLookup().viewAt(xmakeFile)
            assertEquals(
                listOf("one.shared", "two.shared", "two.other", "three.shared"),
                view.inheritedCallableApis.map { it.fullName },
            )
        }
    }

    fun testRebindingChangesTheReceiverWithoutReorderingVisibleNames() {
        code {
            file("original.lua", luaModule("before"))
            file("hidden.lua", luaModule("hidden"))
            file("another.lua", luaModule("other"))
            file("replacement.lua", luaModule("after"))
            targetHook(
                body = """
                    import("original", {alias = "third"})
                    import("hidden", {anonymous = true})
                    import("another", {alias = "second"})
                    import("replacement", {alias = "third"})
                """
            )
        }.editor {
            imports().visibleName("hidden").isNotVisible()
                .visibleName("third").fromImport("replacement")
                .visibleName("second").fromImport("another")
                .visibleModule("third").exposesApis("after")
            assertEquals(listOf("third", "second"), project.testImportLookup().viewAt(xmakeFile).importedNames)
        }
    }
}
