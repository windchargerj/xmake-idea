package io.xmake.lang.xmake.analysis.imports.lookup.path

import io.xmake.lang.XMakeTestCase

/**
 * Import-path lookup coverage for caret-sensitive module child completion.
 */
class ImportPathLookupTest : XMakeTestCase() {

    fun testShadowedImportCallRootDirIsNotUsedForChildModules() {
        myFixture.addFileToProject(
            "modules/shadowed_child.lua",
            ""
        )

        configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    local function import()
                    end
                    import("core.base.<caret>", {rootdir = "modules"})
                end)
            target_end()
            """.trimIndent()
        )

        val childModules = ImportPathLookup { emptyList() }.childModules("", elementAtCaret())

        assertFalse(childModules.contains("shadowed_child"))
    }
}
