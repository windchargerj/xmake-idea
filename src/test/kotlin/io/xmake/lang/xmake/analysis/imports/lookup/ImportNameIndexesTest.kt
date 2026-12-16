package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.imports.importsAt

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
            val view = xmakeFile.importsAt()
            // Completion keeps the first candidate for each short name.
            val candidatesByName = view.inheritedCallableApis.groupBy({ it.name }, { it.fullName })
            assertEquals(
                mapOf(
                    "shared" to listOf("one.shared", "two.shared", "three.shared"),
                    "other" to listOf("two.other"),
                ),
                candidatesByName,
            )
        }
    }

    fun testRebindingReplacesReceiverMembersAndKeepsEachVisibleNameOnce() {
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
            val visibleNames = xmakeFile.importsAt().importedNames
            assertEquals(listOf("second", "third"), visibleNames.sorted())
        }
    }
}
