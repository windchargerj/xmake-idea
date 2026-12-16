package io.xmake.lang.xmake.analysis.imports.lookup.path

import io.xmake.lang.XMakeTestCase

class ImportPathLookupTest : XMakeTestCase() {

    fun testShadowedImportCallRootDirIsNotUsedForChildModules() {
        code {
            file("modules/shadowed_child.lua", "")
            file("project_child.lua", "")
            targetHook(
                body = """
                    import("", {rootdir = "modules"})
                    local function import() end
                    import("core.base.<caret>", {rootdir = "modules"})
                """
            )
        }.editor {
            val firstCall = identifiers("import").first()
            assertEquals(listOf("shadowed_child"), importChildren("", firstCall) { emptyList() })
            val children = importChildren("", position) { emptyList() }
            assertTrue("project_child" in children)
            assertFalse("shadowed_child" in children)
        }
    }

    fun testNoLocalSkipsScriptAndRootDirButKeepsProjectAndExtensionModules() {
        code {
            file("modules/core/base/local_child.lua", "")
            file("core/base/script_child.lua", "")
            file("vendor/core/base/project_child.lua", "")
            file("vendor/core/base/json.lua", "")
            """
            add_moduledirs("vendor")
            target("demo")
                on_load(function (target)
                    import("core.base.<caret>", {rootdir = "modules", nolocal = true})
                end)
            target_end()
            """
        }.editor {
            val children = importChildren(" core.base. ", position) { parent ->
                assertEquals("core.base", parent)
                listOf("option", "json", "option")
            }
            assertEquals(listOf("json", "option", "project_child"), children)
        }
    }
}
